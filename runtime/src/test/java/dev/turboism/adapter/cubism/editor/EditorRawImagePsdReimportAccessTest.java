package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic host-free coverage for grant-backed external PSD raw-image replacement. */
public class EditorRawImagePsdReimportAccessTest {

    @BeforeEach
    void resetFixture() {
        SyntheticReplaceProcess.reset();
        SyntheticPsdParser.failNextParse = false;
        SyntheticPsdParser.lastParsedFile = null;
        SyntheticPsdParser.lastConstructedName = null;
    }

    @Test
    void replacesMatchedRawImagesStagesRegularFileAndCleansUpStage(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated-character.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var target2 = new SyntheticRawLayeredImage("raw-2", "Outfit.psd");
        final var modelSource = new SyntheticModelSource(
                new SyntheticTextureManager(List.of(new SyntheticWrapper(target1), new SyntheticWrapper(target2))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1"), new RawImageId("raw-2")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals("reimport.psd", result.commandId());
        assertSame(app, SyntheticReplaceProcess.lastAppController);
        assertSame(document, SyntheticReplaceProcess.lastDocument);
        assertEquals(List.of(target1, target2), SyntheticReplaceProcess.lastTargets);
        assertEquals("updated-character.psd", SyntheticPsdParser.lastConstructedName);
        assertNotEquals(psd.toFile(), SyntheticReplaceProcess.lastStage);
        assertFalse(
                SyntheticReplaceProcess.lastStage.exists(),
                "temporary staged PSD must be deleted after native replace completes");
        assertEquals(1, SyntheticReplaceProcess.callCount);
    }

    @Test
    void rejectsMissingRawImageTargetBeforeStagingOrNativeMutation(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1"), new RawImageId("raw-missing")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void rejectsWhenCubismEditIsAlreadyInProgress(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(true));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"), app, document, modelSource, List.of(new RawImageId("raw-1")), psd, "reimport.psd");

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void rejectsEmptyPsdFileAndReportsFailedWhenParseFails(@TempDir final Path temp) throws Exception {
        final Path emptyPsd = temp.resolve("empty.psd");
        Files.writeString(emptyPsd, "");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult emptyResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                emptyPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.REJECTED, emptyResult.status());

        final Path corruptPsd = temp.resolve("corrupt.psd");
        Files.writeString(corruptPsd, "not-a-valid-psd");
        SyntheticPsdParser.failNextParse = true;
        final EditorCommandResult parseResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                corruptPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.FAILED, parseResult.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    private static VerifiedMemberResolver resolver(final String version) {
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                        internal(EditorRawImagePsdReplaceNativeFixture.SyntheticAppController.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                        internal(EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                        EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class,
                        "getCurrentEditMode",
                        "()L" + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode.class) + ";"));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                        EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode.class,
                        "isEditing",
                        "()Z"));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                        internal(SyntheticRawLayeredImage.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                        internal(SyntheticReplaceProcess.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                        internal(SyntheticReplaceProcess.class),
                        "INSTANCE",
                        "L" + internal(SyntheticReplaceProcess.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                        SyntheticReplaceProcess.class,
                        "a",
                        "(L" + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticAppController.class) + ";L"
                                + internal(SyntheticRawLayeredImage.class)
                                + ";Ljava/io/File;L"
                                + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class)
                                + ";Ljava/util/List;)V"));

        // Source binding & PSD parse selectors
        selectors.put(
                EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                        SyntheticModelSource.class,
                        "getTextureManager",
                        "()L" + internal(SyntheticTextureManager.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                        SyntheticTextureManager.class,
                        "getRawImages",
                        "()Ljava/util/List;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                        SyntheticWrapper.class,
                        "getImage",
                        "()L" + internal(SyntheticRawLayeredImage.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getGuid",
                        "()L" + internal(SyntheticGuid.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getName",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                        SyntheticGuid.class,
                        "getValue",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS, internal(SyntheticPsdDoc.class)));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                        internal(SyntheticPsdParser.class),
                        "INSTANCE",
                        "L" + internal(SyntheticPsdParser.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                        SyntheticPsdParser.class,
                        "parse",
                        "(Ljava/io/File;ZZ)L" + internal(SyntheticPsdDoc.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                StaticSelector.constructor(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                        internal(SyntheticRawLayeredImage.class),
                        "(L" + internal(SyntheticPsdDoc.class) + ";Ljava/io/File;Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));

        return TestVerifiedResolvers.create(
                version,
                EditorRawImagePsdReplaceSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID),
                List.copyOf(selectors.values()),
                EditorRawImagePsdReimportAccessTest.class.getClassLoader());
    }

    public static final class SyntheticReplaceProcess {
        public static final SyntheticReplaceProcess INSTANCE = new SyntheticReplaceProcess();
        public static EditorRawImagePsdReplaceNativeFixture.SyntheticAppController lastAppController;
        public static SyntheticRawLayeredImage lastIncoming;
        public static File lastStage;
        public static EditorRawImagePsdReplaceNativeFixture.SyntheticDocument lastDocument;
        public static List<SyntheticRawLayeredImage> lastTargets;
        public static int callCount;

        public static void reset() {
            lastAppController = null;
            lastIncoming = null;
            lastStage = null;
            lastDocument = null;
            lastTargets = null;
            callCount = 0;
        }

        public void a(
                final EditorRawImagePsdReplaceNativeFixture.SyntheticAppController appController,
                final SyntheticRawLayeredImage incoming,
                final File stage,
                final EditorRawImagePsdReplaceNativeFixture.SyntheticDocument document,
                final List<SyntheticRawLayeredImage> targets) {
            callCount++;
            lastAppController = appController;
            lastIncoming = incoming;
            lastStage = stage;
            lastDocument = document;
            lastTargets = List.copyOf(targets);
        }
    }

    public static final class SyntheticModelSource {
        private final SyntheticTextureManager textureManager;

        public SyntheticModelSource(final SyntheticTextureManager textureManager) {
            this.textureManager = textureManager;
        }

        public SyntheticTextureManager getTextureManager() {
            return textureManager;
        }
    }

    public static final class SyntheticTextureManager {
        private final List<SyntheticWrapper> rawImages;

        public SyntheticTextureManager(final List<SyntheticWrapper> rawImages) {
            this.rawImages = new java.util.ArrayList<>(rawImages);
        }

        public List<SyntheticWrapper> getRawImages() {
            return rawImages;
        }
    }

    public static final class SyntheticWrapper {
        private final SyntheticRawLayeredImage image;

        public SyntheticWrapper(final SyntheticRawLayeredImage image) {
            this.image = image;
        }

        public SyntheticRawLayeredImage getImage() {
            return image;
        }
    }

    public static final class SyntheticGuid {
        private final String value;

        public SyntheticGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class SyntheticPsdDoc {}

    public static final class SyntheticRawLayeredImage {
        private final SyntheticGuid guid;
        private final String name;

        public SyntheticRawLayeredImage(final String id, final String name) {
            this.guid = new SyntheticGuid(id);
            this.name = name;
        }

        public SyntheticRawLayeredImage(final SyntheticPsdDoc doc, final File file, final String name) {
            this.guid = new SyntheticGuid("incoming-" + name);
            this.name = name;
            SyntheticPsdParser.lastConstructedName = name;
        }

        public SyntheticGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class SyntheticPsdParser {
        public static final SyntheticPsdParser INSTANCE = new SyntheticPsdParser();
        static boolean failNextParse;
        static File lastParsedFile;
        static String lastConstructedName;

        public SyntheticPsdDoc parse(final File file, final boolean a, final boolean b) {
            lastParsedFile = file;
            if (failNextParse) {
                throw new IllegalArgumentException("corrupt PSD");
            }
            return new SyntheticPsdDoc();
        }
    }
}
