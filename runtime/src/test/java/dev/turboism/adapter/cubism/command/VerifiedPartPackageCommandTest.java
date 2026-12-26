package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic host tests for modal-free {@code .cmp3} part package export, import, and inspect. */
class VerifiedPartPackageCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsRequestedPartsAndHonorsIncludeDescendantsAndValidation() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path out = tempDir.resolve("hair.cmp3");
        EditorCommandResult withDesc = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                out,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, withDesc.status());
        assertEquals(List.of("PartHead", "PartHair"), host.lastExportedPartIds);
        assertTrue(Files.exists(out));

        Path outShallow = tempDir.resolve("head_only.cmp3");
        EditorCommandResult withoutDesc = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                outShallow,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), false))));
        assertEquals(EditorCommandResult.Status.EXECUTED, withoutDesc.status());
        assertEquals(List.of("PartHead"), host.lastExportedPartIds);

        // Missing Part ID rejected
        EditorCommandResult missingPart = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                tempDir.resolve("missing.cmp3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("NoSuchPart")), true))));
        assertEquals(EditorCommandResult.Status.REJECTED, missingPart.status());

        // Non-.cmp3 extension rejected
        EditorCommandResult wrongExt = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                tempDir.resolve("wrong.cmo3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), true))));
        assertEquals(EditorCommandResult.Status.REJECTED, wrongExt.status());
    }

    @Test
    void importsCompatiblePackageResetsTextureInputRestoresSelectionAndEnforcesGuards() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("accessory.cmp3");
        Files.writeString(cmp3, "cmp3-payload");

        // Pre-existing selection that must be restored after targetParentPartId import
        FakePart initialSelected = host.parts.get(0);
        host.selector.selected.add(initialSelected);

        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNewAccessory", List.of())),
                List.of(new FakeParam("ParamAccessory")),
                List.of("Deformer1"),
                List.of(),
                Map.of("img1", "data"),
                Map.of(),
                Map.of("atlas1", "data"),
                List.of());

        EditorCommandResult imported = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.EXECUTED, imported.status());
        assertEquals(1, host.importCalls);
        assertEquals(1, host.resetTextureInputCalls);
        assertEquals(List.of("PartHair"), host.selectionDuringImport);
        assertEquals(List.of(initialSelected), host.selector.selected);

        // Backward-compatibility guard: fileBuildVersion > hostBuildVersion rejected BEFORE deserializeFromFile
        host.deserializeCalls = 0;
        host.nextXmlVersion = "50400";
        EditorCommandResult tooNew = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.REJECTED, tooNew.status());
        assertEquals(0, host.deserializeCalls, "Higher-version .cmp3 must be rejected before deserializing");
        assertEquals(1, host.importCalls);
        assertEquals(1, host.resetTextureInputCalls);

        // FAIL_ON_ID_CONFLICT rejects duplicate Part ID without mutating model
        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartHead", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        EditorCommandResult conflict = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.empty(), EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT))));
        assertEquals(EditorCommandResult.Status.REJECTED, conflict.status());
        assertEquals(1, host.importCalls);

        // Missing targetParentPartId rejected without mutating
        EditorCommandResult missingParent = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("NoSuchParent")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.REJECTED, missingParent.status());
        assertEquals(1, host.importCalls);
    }

    @Test
    void inspectsCompatibleAndIncompatiblePackagesWithoutMutatingHost() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("inspect.cmp3");
        Files.writeString(cmp3, "cmp3-payload");

        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartRibbon", List.of()), "ArtMeshRibbon"),
                List.of(new FakeParam("ParamRibbonX")),
                List.of("WarpRibbon"),
                List.of(new FakeParam("ParamRibbonY")),
                Map.of("img1", "data"),
                Map.of("raw1", "data"),
                Map.of("atlas1", "data"),
                List.of("Brush1"));

        PartPackageSummary compatible = ops.inspectModelPartPackage(cmp3);
        assertTrue(compatible.compatibleWithHost());
        assertEquals(50300L, compatible.formatBuildVersion());
        assertEquals(50305, compatible.hostFormatBuildVersion());
        assertEquals(2, compatible.objectCount());
        assertEquals(1, compatible.partCount());
        assertEquals(1, compatible.deformerCount());
        assertEquals(2, compatible.parameterCount());
        assertEquals(1, compatible.modelImageCount());
        assertEquals(1, compatible.rawImageCount());
        assertEquals(1, compatible.textureAtlasCount());
        assertEquals(1, compatible.brushCount());
        assertEquals(List.of(new PartId("PartRibbon")), compatible.partIds());
        assertEquals(List.of("ParamRibbonX", "ParamRibbonY"), compatible.parameterIds());
        assertEquals(0, host.importCalls);

        // Incompatible higher-version package returns compatibleWithHost=false without deserializing
        host.deserializeCalls = 0;
        host.nextXmlVersion = "60000";
        PartPackageSummary incompatible = ops.inspectModelPartPackage(cmp3);
        assertFalse(incompatible.compatibleWithHost());
        assertEquals(60000L, incompatible.formatBuildVersion());
        assertEquals(50305, incompatible.hostFormatBuildVersion());
        assertEquals(0, incompatible.objectCount());
        assertEquals(0, host.deserializeCalls);
    }

    // ---- Synthetic Cubism Host Fixture ----

    public static final class FakePartPackageHost {
        static FakePartPackageHost ACTIVE;
        final int hostBuildVersion;
        final List<FakePart> parts = new ArrayList<>();
        final FakeSelector selector = new FakeSelector();
        final FakeEditMode editMode = new FakeEditMode(selector);
        final FakeModelSource modelSource = new FakeModelSource(parts);
        final FakeModelingDoc modelingDoc = new FakeModelingDoc(modelSource);
        final FakeModelingView modelingView = new FakeModelingView(modelingDoc);
        final FakeApp app = new FakeApp(this, modelingView, editMode);

        List<String> lastExportedPartIds = List.of();
        List<String> selectionDuringImport = List.of();
        String nextXmlVersion = "50300";
        FakePartExportData nextDeserialized;
        int deserializeCalls;
        int importCalls;
        int resetTextureInputCalls;

        FakePartPackageHost(final int hostBuildVersion) {
            this.hostBuildVersion = hostBuildVersion;
            FakePart hair = new FakePart("PartHair", List.of());
            FakePart head = new FakePart("PartHead", List.of(hair));
            parts.add(head);
            parts.add(hair);
            ACTIVE = this;
        }

        VerifiedTypedEditorCommandOperations ops(final String version) {
            final List<StaticSelector> s = new ArrayList<>();
            s.add(sm(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    FakeApp.class,
                    "getInstance",
                    "()" + desc(FakeApp.class)));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    FakeApp.class,
                    "getCurrentViewContext",
                    "()" + desc(FakeModelingView.class)));
            s.add(c(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, FakeModelingView.class));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                    FakeModelingView.class,
                    "getDocument",
                    "()" + desc(FakeModelingDoc.class)));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                    FakeModelingDoc.class,
                    "getModelSource",
                    "()" + desc(FakeModelSource.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARTS,
                    FakeModelSource.class,
                    "getAllParts",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARAMETERS,
                    FakeModelSource.class,
                    "getAllParameters",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_ID,
                    FakePart.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PARAM_GET_ID,
                    FakeParam.class,
                    "getId",
                    "()Ljava/lang/String;"));

            // Part package selectors
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_CONSTANTS_INSTANCE,
                    FakeConstants.class,
                    "INSTANCE",
                    desc(FakeConstants.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_FILE_EXTENSION,
                    FakeConstants.class,
                    "getFileExtension",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_FORMAT_VERSION,
                    FakeConstants.class,
                    "getFormatVersion",
                    "()I"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                    FakeApp.class,
                    "getCurrentEditMode",
                    "()" + desc(FakeEditMode.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_APP_RESET_TEXTURE_INPUT,
                    FakeApp.class,
                    "command_resetTextureInput",
                    "()V"));
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_EDIT_MODE_MAIN, FakeEditMode.class));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_EDIT_MODE_SELECTOR,
                    FakeEditMode.class,
                    "getSelector",
                    "()" + desc(FakeSelector.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_SELECTED_OBJECTS,
                    FakeSelector.class,
                    "getSelectedObjects",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_CLEAR,
                    FakeSelector.class,
                    "clear",
                    "()V"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_ADD,
                    FakeSelector.class,
                    "add",
                    "(Ljava/lang/Object;I)V"));
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_PART_SOURCE, FakePart.class));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_PART_ALL_DESCENDANTS,
                    FakePart.class,
                    "getAllDescendant",
                    "(Z)Ljava/util/List;"));
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_CLASS, FakePartExportData.class));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_COMPANION,
                    FakePartExportData.class,
                    "Companion",
                    desc(FakePartExportCompanion.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_COMPANION_EXPORT,
                    FakePartExportCompanion.class,
                    "create",
                    "(" + desc(FakeEditMode.class) + desc(FakeModelSource.class) + "Ljava/util/List;)"
                            + desc(FakePartExportData.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_COMPANION_IMPORT,
                    FakePartExportCompanion.class,
                    "importData",
                    "(" + desc(FakeEditMode.class) + desc(FakeModelSource.class) + desc(FakePartExportData.class)
                            + desc(FakeClipboardContext.class) + ")V"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_COPY_OBJECTS,
                    FakePartExportData.class,
                    "getCopyObjects",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_PARAMS_COPIED,
                    FakePartExportData.class,
                    "getParamsCopied",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_TARGET_DEFORMERS,
                    FakePartExportData.class,
                    "getTargetDeformers",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                    FakePartExportData.class,
                    "getParamsDeformers",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_MODEL_IMAGES,
                    FakePartExportData.class,
                    "getModelImages",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_RAW_IMAGES,
                    FakePartExportData.class,
                    "getRawImages",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_TEXTURE_ATLASES,
                    FakePartExportData.class,
                    "getTextureAtlases",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_BRUSHES,
                    FakePartExportData.class,
                    "getBrushes",
                    "()Ljava/util/List;"));
            s.add(ctor(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE,
                    FakeClipboardContext.class));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_INSTANCE,
                    FakeSerializer.class,
                    "INSTANCE",
                    desc(FakeSerializer.class)));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_COMPRESS_FAST,
                    FakeCompressOption.class,
                    "FAST",
                    desc(FakeCompressOption.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_WRITE_FILE,
                    FakeSerializer.class,
                    "serializeToFile",
                    "(Ljava/io/File;Ljava/lang/Object;Z" + desc(FakeCompressOption.class)
                            + "Ljava/lang/Object;Ljava/util/Map;ZI)Z"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_READ_FILE,
                    FakeSerializer.class,
                    "deserializeFromFile",
                    "(Ljava/io/File;Ljava/util/Map;IZ)Ljava/lang/Object;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_READ_XML,
                    FakeSerializer.class,
                    "getXmlFromSerializedFile",
                    "(Ljava/io/File;)" + desc(FakeXmlDoc.class)));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                    FakeSerializeDef.class,
                    "INSTANCE",
                    desc(FakeSerializeDef.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY,
                    FakeSerializeDef.class,
                    "getVersionKey",
                    "()Ljava/lang/String;"));

            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    version,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    s,
                    FakePartPackageHost.class.getClassLoader());
            return new VerifiedTypedEditorCommandOperations(
                    resolver, null, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE, null, null, null);
        }

        private static String desc(final Class<?> type) {
            return "L" + type.getName().replace('.', '/') + ";";
        }

        private static StaticSelector c(final String alias, final Class<?> type) {
            return StaticSelector.classSelector(alias, type.getName().replace('.', '/'));
        }

        private static StaticSelector m(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.method(alias, owner.getName().replace('.', '/'), name, descriptor);
        }

        private static StaticSelector sm(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.staticMethod(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    descriptor,
                    java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.STATIC);
        }

        private static StaticSelector f(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.field(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    descriptor,
                    java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.STATIC);
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner) {
            return StaticSelector.constructor(
                    alias, owner.getName().replace('.', '/'), "()V", java.lang.reflect.Modifier.PUBLIC);
        }
    }

    public static final class FakeApp {
        final FakePartPackageHost host;
        final FakeModelingView view;
        final FakeEditMode editMode;

        FakeApp(final FakePartPackageHost host, final FakeModelingView view, final FakeEditMode editMode) {
            this.host = host;
            this.view = view;
            this.editMode = editMode;
        }

        public static FakeApp getInstance() {
            return FakePartPackageHost.ACTIVE.app;
        }

        public FakeModelingView getCurrentViewContext() {
            return view;
        }

        public FakeEditMode getCurrentEditMode() {
            return editMode;
        }

        public void command_resetTextureInput() {
            host.resetTextureInputCalls++;
        }
    }

    public static final class FakeModelingView {
        final FakeModelingDoc doc;

        FakeModelingView(final FakeModelingDoc doc) {
            this.doc = doc;
        }

        public FakeModelingDoc getDocument() {
            return doc;
        }
    }

    public static final class FakeModelingDoc {
        final FakeModelSource modelSource;

        FakeModelingDoc(final FakeModelSource modelSource) {
            this.modelSource = modelSource;
        }

        public FakeModelSource getModelSource() {
            return modelSource;
        }
    }

    public static final class FakeModelSource {
        final List<FakePart> parts;

        FakeModelSource(final List<FakePart> parts) {
            this.parts = parts;
        }

        public List<FakePart> getAllParts() {
            return parts;
        }

        public List<FakeParam> getAllParameters() {
            return List.of();
        }
    }

    public static final class FakeEditMode {
        final FakeSelector selector;

        FakeEditMode(final FakeSelector selector) {
            this.selector = selector;
        }

        public FakeSelector getSelector() {
            return selector;
        }
    }

    public static final class FakeSelector {
        final List<Object> selected = new ArrayList<>();

        public List<Object> getSelectedObjects() {
            return new ArrayList<>(selected);
        }

        public void clear() {
            selected.clear();
        }

        public void add(final Object item, final int mode) {
            selected.add(item);
        }
    }

    public static final class FakePart {
        final String id;
        final List<FakePart> children;

        FakePart(final String id, final List<FakePart> children) {
            this.id = id;
            this.children = children;
        }

        public String getId() {
            return id;
        }

        public List<FakePart> getAllDescendant(final boolean includeSelf) {
            List<FakePart> result = new ArrayList<>();
            if (includeSelf) result.add(this);
            result.addAll(children);
            return result;
        }
    }

    public static final class FakeParam {
        final String id;

        FakeParam(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    public static final class FakeClipboardContext {
        public FakeClipboardContext() {}
    }

    public static final class FakePartExportData {
        public static final FakePartExportCompanion Companion = new FakePartExportCompanion();

        final List<Object> copyObjects;
        final List<FakeParam> paramsCopied;
        final List<Object> targetDeformers;
        final List<FakeParam> paramsDeformers;
        final Map<String, Object> modelImages;
        final Map<String, Object> rawImages;
        final Map<String, Object> textureAtlases;
        final List<Object> brushes;

        FakePartExportData(
                final List<Object> copyObjects,
                final List<FakeParam> paramsCopied,
                final List<Object> targetDeformers,
                final List<FakeParam> paramsDeformers,
                final Map<String, Object> modelImages,
                final Map<String, Object> rawImages,
                final Map<String, Object> textureAtlases,
                final List<Object> brushes) {
            this.copyObjects = copyObjects;
            this.paramsCopied = paramsCopied;
            this.targetDeformers = targetDeformers;
            this.paramsDeformers = paramsDeformers;
            this.modelImages = modelImages;
            this.rawImages = rawImages;
            this.textureAtlases = textureAtlases;
            this.brushes = brushes;
        }

        public List<Object> getCopyObjects() {
            return copyObjects;
        }

        public List<FakeParam> getParamsCopied() {
            return paramsCopied;
        }

        public List<Object> getTargetDeformers() {
            return targetDeformers;
        }

        public List<FakeParam> getParamsDeformers() {
            return paramsDeformers;
        }

        public Map<String, Object> getModelImages() {
            return modelImages;
        }

        public Map<String, Object> getRawImages() {
            return rawImages;
        }

        public Map<String, Object> getTextureAtlases() {
            return textureAtlases;
        }

        public List<Object> getBrushes() {
            return brushes;
        }
    }

    public static final class FakePartExportCompanion {
        public FakePartExportData create(
                final FakeEditMode editMode, final FakeModelSource modelSource, final List<?> targets) {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            host.lastExportedPartIds = targets.stream()
                    .filter(FakePart.class::isInstance)
                    .map(p -> ((FakePart) p).id)
                    .toList();
            return new FakePartExportData(
                    new ArrayList<>(targets), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        }

        public void importData(
                final FakeEditMode editMode,
                final FakeModelSource modelSource,
                final FakePartExportData data,
                final FakeClipboardContext clipboard) {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            host.importCalls++;
            host.selectionDuringImport = editMode.selector.selected.stream()
                    .filter(FakePart.class::isInstance)
                    .map(p -> ((FakePart) p).id)
                    .toList();
        }
    }

    public static final class FakeConstants {
        public static final FakeConstants INSTANCE = new FakeConstants();

        public String getFileExtension() {
            return "cmp3";
        }

        public int getFormatVersion() {
            return FakePartPackageHost.ACTIVE.hostBuildVersion;
        }
    }

    public enum FakeCompressOption {
        FAST
    }

    public static final class FakeSerializer {
        public static final FakeSerializer INSTANCE = new FakeSerializer();

        public boolean serializeToFile(
                final File file,
                final Object data,
                final boolean xml,
                final FakeCompressOption compress,
                final Object unused,
                final Map<String, Object> opts,
                final boolean encrypt,
                final int buildVersion) {
            try {
                Files.writeString(file.toPath(), "cmp3:" + buildVersion);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        public Object deserializeFromFile(
                final File file, final Map<String, Object> opts, final int buildVersion, final boolean showDialog) {
            assertFalse(showDialog, "Must never pass showDialog=true to deserializeFromFile");
            FakePartPackageHost.ACTIVE.deserializeCalls++;
            return FakePartPackageHost.ACTIVE.nextDeserialized;
        }

        public FakeXmlDoc getXmlFromSerializedFile(final File file) {
            return new FakeXmlDoc(FakePartPackageHost.ACTIVE.nextXmlVersion);
        }
    }

    public static final class FakeXmlDoc {
        final String version;

        FakeXmlDoc(final String version) {
            this.version = version;
        }

        public FakeXmlElement getRootElement() {
            return new FakeXmlElement(version);
        }
    }

    public static final class FakeXmlElement {
        final String version;

        FakeXmlElement(final String version) {
            this.version = version;
        }

        public String getAttributeValue(final String key) {
            return "file_format_version".equals(key) ? version : null;
        }
    }

    public static final class FakeSerializeDef {
        public static final FakeSerializeDef INSTANCE = new FakeSerializeDef();

        public String getVersionKey() {
            return "file_format_version";
        }
    }
}
