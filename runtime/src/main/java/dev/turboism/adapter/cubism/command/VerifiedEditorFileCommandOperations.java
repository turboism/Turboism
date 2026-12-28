package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceVetoedException;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationModelReplacementService;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.command.MtnMotionNormalizer;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Consumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 */
final class VerifiedEditorFileCommandOperations {

    private static final String TEXTURE_ENCODE_WORKER_PREFIX =
            RuntimeThreads.THREAD_NAME_PREFIX + "-embedded-export-png";
    private static final int MAX_TEXTURE_ENCODE_WORKERS = 8;
    private static final int TEXTURE_ENCODE_QUEUE_CAPACITY = 256;
    private static final int TEXTURE_ENCODE_WORKER_COUNT = Math.max(
            1, Math.min(MAX_TEXTURE_ENCODE_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService TEXTURE_ENCODE_LANE = RuntimeThreads.fixedLane(
            TEXTURE_ENCODE_WORKER_COUNT,
            TEXTURE_ENCODE_QUEUE_CAPACITY,
            RuntimeThreads.daemonThreads(TEXTURE_ENCODE_WORKER_PREFIX));

    @FunctionalInterface
    interface TexturePngEncoder {
        byte[] encode(CubismExportTexture texture, boolean allowParallelStrips) throws IOException;
    }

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
    static final String ANIMATION_RESOURCE_MANAGER = "cubism.editor-command.file.animation.resource-manager";
    static final String RESOURCE_MANAGER_GET_RESOURCE_FOR =
            "cubism.editor-command.file.resource-manager.get-resource-for";
    static final String RESOURCE_MANAGER_ROOT_GROUP = "cubism.editor-command.file.resource-manager.root-group";
    static final String RESOURCE_MANAGER_UPDATE_MAP = "cubism.editor-command.file.resource-manager.update-map";
    static final String RESOURCE_LINKED_SOUND = "cubism.editor-command.file.resource.linked-sound";
    static final String RESOURCE_LINKED_SOUND_CREATE = "cubism.editor-command.file.resource.linked-sound-create";
    static final String RESOURCE_GROUP_ADD = "cubism.editor-command.file.resource-group.add";
    static final String SCENE_ALL_TRACKS = "cubism.editor-command.file.scene.all-tracks";
    static final String SCENE_ALL_SOUND_TRACKS = "cubism.editor-command.file.scene.all-sound-tracks";
    static final String TRACK_LIVE2D_MODEL = "cubism.editor-command.file.track.live2d-model";
    static final String TRACK_MOTION_EXPORTABLE = "cubism.editor-command.file.track.motion-exportable";
    static final String TRACK_RESET_MODEL = "cubism.editor-command.file.track.reset-model";
    static final String TRACK_RESOURCE_REF = "cubism.editor-command.file.track.resource-ref";
    static final String RESOURCE_LINKED_MODEL = "cubism.editor-command.file.resource.linked-model";
    static final String RESOURCE_LINKED_MODEL_CREATE = "cubism.editor-command.file.resource.linked-model-create";
    static final String RESOURCE_LINKED_MODEL_RELOAD = "cubism.editor-command.file.resource.linked-model-reload";
    static final String RESOURCE_REF_RELOAD = "cubism.editor-command.file.resource-ref.reload";
    static final String RESOURCE_RELOAD_CONTEXT_COMPANION =
            "cubism.editor-command.file.resource.reload-context-companion";
    static final String RESOURCE_RELOAD_CONTEXT_CREATE = "cubism.editor-command.file.resource.reload-context-create";
    static final String RESOURCE_FILE_BASE = "cubism.editor-command.file.resource.file-base";
    static final String RESOURCE_SET_SRC_FILE = "cubism.editor-command.file.resource.set-src-file";
    static final String RESOURCE_FIRE_RELOAD = "cubism.editor-command.file.resource.fire-reload";
    static final String SCENE_RESET_ALL_VIEW_CONTEXT =
            "cubism.editor-command.file.scene-document.reset-all-view-context";

    static final String SERIALIZE_INSTANCE = "cubism.editor-command.file.serialize.instance";
    static final String SERIALIZE_GET_XML_FROM_FILE = "cubism.editor-command.file.serialize.get-xml-from-file";
    static final String SERIALIZE_READ_XML = "cubism.editor-command.file.serialize.read-xml";
    static final String ANIMATION_CLASS = "cubism.editor-command.file.animation.class";
    static final String ANIMATION_SCENES = "cubism.editor-command.file.animation.scenes";
    static final String IMPORT_SCENE_INSTANCE = "cubism.editor-command.file.import-scene.instance";
    static final String IMPORT_SCENE_REBIND_RESOURCES = "cubism.editor-command.file.import-scene.rebind-resources";
    static final String COPY_PARAM_MODE_NEW_GUID = "cubism.editor-command.file.copy-param.mode-new-guid";
    static final String COPY_PARAM_CREATE = "cubism.editor-command.file.copy-param.create";
    static final String COPY_PARAM_DRIVE = "cubism.editor-command.file.copy-param.drive";
    static final String SCENE_SOURCE_DEEP_COPY = "cubism.editor-command.file.scene-source.deep-copy";
    static final String ANIMATION_CONTENT_ADD_SCENE = "cubism.editor-command.file.animation-content.add-scene";
    static final String ANIMATION_CONTENT_SCENE_DOCS = "cubism.editor-command.file.animation-content.scene-docs";
    static final String ANIMATION_CONTENT_DELETE_SCENE = "cubism.editor-command.file.animation-content.delete-scene";
    static final String ANIMATION_CONTENT_COMPLETE_PACK = "cubism.editor-command.file.animation-content.complete-pack";
    static final String COMPLETE_PACK_UPDATE_MANAGER = "cubism.editor-command.file.complete-pack.update-manager";
    static final String UPDATE_MANAGER_UPDATE_SCENE = "cubism.editor-command.file.update-manager.update-scene";
    static final String ANIMATION_CONTENT_UPDATE_LAST_MODIFIED =
            "cubism.editor-command.file.animation-content.update-last-modified";

    static final String MOTION_EXPORTER_CREATE = "cubism.editor-command.file.motion.exporter-create";
    static final String MOTION_EXPORT_JSON = "cubism.editor-command.file.motion.export-json";
    static final String MOTION_RESULT_SUCCESS = "cubism.editor-command.file.motion.result-success";
    static final String MOTION_RESULT_JSON = "cubism.editor-command.file.motion.result-json";
    static final String MOTION_IMPORTER_INSTANCE = "cubism.editor-command.file.motion.importer-instance";
    static final String MOTION_IMPORT_JSON = "cubism.editor-command.file.motion.import-json";
    static final String MOTION_IMPORT_RESULT_DURATION = "cubism.editor-command.file.motion.import-result-duration";
    static final String MOTION_IMPORT_RESULT_BEZIER_RESTRICTED =
            "cubism.editor-command.file.motion.import-result-bezier-restricted";
    static final String MOTION_IMPORT_CALLBACK = "cubism.editor-command.file.motion.import-callback";
    static final String MOTION_IMPORT_CALLBACK_VERSION = "cubism.editor-command.file.motion.import-callback-version";
    static final String MOTION_IMPORT_CALLBACK_ERROR = "cubism.editor-command.file.motion.import-callback-error";

    static final String MOTION_IMPORT_SCENE_CHECK_LABEL = "Cubism motion import scene check";
    static final String MOTION_IMPORT_HOST_LABEL = "Cubism motion import host import";

    private static final long MAX_MOTION_IMPORT_BYTES = MtnMotionNormalizer.MAX_MTN_BYTES;
    private static final int MAX_MOTION_JSON_DEPTH = 64;
    private static final int SUPPORTED_MOTION3_VERSION = 3;
    private static final int MOTION_IMPORT_READ_CHUNK = 8192;

    static final String MEDIA_APP_CTRL_INSTANCE = "cubism.editor-command.file.media.app-ctrl-instance";
    static final String MEDIA_SCENE_WIDTH = "cubism.editor-command.file.media.scene-width";
    static final String MEDIA_SCENE_HEIGHT = "cubism.editor-command.file.media.scene-height";
    static final String MEDIA_CANVAS_CREATE = "cubism.editor-command.file.media.canvas-create";
    static final String MEDIA_ARRAY_LIST_CREATE = "cubism.editor-command.file.media.array-list-create";
    static final String MEDIA_FRAME_TIME_CREATE = "cubism.editor-command.file.media.frame-time-create";
    static final String MEDIA_FRAME_TIME_SET = "cubism.editor-command.file.media.frame-time-set";
    static final String MEDIA_RENDER_CTX_CREATE = "cubism.editor-command.file.media.render-ctx-create";
    static final String MEDIA_RENDER_CTX_DISPOSE = "cubism.editor-command.file.media.render-ctx-dispose";
    static final String MEDIA_RENDER_CTX_RENDER_FRAME = "cubism.editor-command.file.media.render-ctx-render-frame";
    static final String MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE =
            "cubism.editor-command.file.media.writable-image.buffered-image";
    static final String MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE =
            "cubism.editor-command.file.media.image-unpremultiply.instance";
    static final String MEDIA_IMAGE_UNPREMULTIPLY_APPLY = "cubism.editor-command.file.media.image-unpremultiply.apply";
    static final String MEDIA_WRITABLE_IMAGE_WRITE_IMAGE =
            "cubism.editor-command.file.media.writable-image.write-image";
    static final String MEDIA_PROGRESS_MONITOR_DEFAULT = "cubism.editor-command.file.media.progress-monitor.default";
    static final String MEDIA_EXPORT_GIF = "cubism.editor-command.file.media.export-gif";
    static final String MEDIA_SOUND_TRACK = "cubism.editor-command.file.media.sound-track";
    static final String MEDIA_SOUND_TRACK_DEFAULT_VOLUME =
            "cubism.editor-command.file.media.sound-track.default-volume";
    static final String MEDIA_SOUND_TRACK_START_FRAME = "cubism.editor-command.file.media.sound-track.start-frame";
    static final String MEDIA_TRACK_IS_SOUND_TRACK = "cubism.editor-command.file.media.track.is-sound-track";
    static final String MEDIA_TRACK_MUTE = "cubism.editor-command.file.media.track.mute";
    static final String MEDIA_TRACK_VISIBLE_IN_HIERARCHY =
            "cubism.editor-command.file.media.track.visible-in-hierarchy";
    static final String MEDIA_TRACK_SOLO_OR_VISIBLE = "cubism.editor-command.file.media.track.solo-or-visible";
    static final String MEDIA_TRACK_START = "cubism.editor-command.file.media.track.start";
    static final String MEDIA_TRACK_INTERNAL_OFFSET = "cubism.editor-command.file.media.track.internal-offset";
    static final String MEDIA_TRACK_DURATION = "cubism.editor-command.file.media.track.duration";
    static final String MEDIA_TRACK_IS_REPEAT = "cubism.editor-command.file.media.track.is-repeat";
    static final String MEDIA_TRACK_SOUND_EFFECT = "cubism.editor-command.file.media.track.sound-effect";
    static final String MEDIA_LINKED_TRACK_RESOURCE_REF = "cubism.editor-command.file.media.linked-track.resource-ref";
    static final String MEDIA_RESOURCE_REF_SRC_FILE = "cubism.editor-command.file.media.resource-ref.src-file";
    static final String MEDIA_SOUND_EFFECT_ATTR_VOLUME = "cubism.editor-command.file.media.sound-effect.attr-volume";
    static final String MEDIA_ATTR_VOLUME_DOUBLE_VALUE = "cubism.editor-command.file.media.attr-volume.double-value";
    static final String MEDIA_ATTR_VOLUME_KEY_FRAMES = "cubism.editor-command.file.media.attr-volume.key-frames";
    static final String MEDIA_SOUND_TRACK_ENTRY_TRACK = "cubism.editor-command.file.media.sound-track-entry.track";
    static final String MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK =
            "cubism.editor-command.file.media.sound-track-entry.parent-scene-track";
    static final String MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME =
            "cubism.editor-command.file.media.sound-track-entry.effective-start-frame";
    static final String SCENE_MOVIE_INFO = "cubism.editor-command.file.scene.movie-info";
    static final String MOVIE_INFO_FPS = "cubism.editor-command.file.movie-info.fps";
    static final String MOVIE_INFO_DURATION = "cubism.editor-command.file.movie-info.duration";

    static final String CREATE_SCENE_FROM_SOUNDS_INSTANCE =
            "cubism.editor-command.file.create-scene-from-sounds.instance";
    static final String CREATE_SCENE_FROM_SOUNDS_EXECUTE =
            "cubism.editor-command.file.create-scene-from-sounds.execute";

    static final String PART_PACKAGE_CONSTANTS_INSTANCE = "cubism.editor-command.file.part-package.constants-instance";
    static final String PART_PACKAGE_FILE_EXTENSION = "cubism.editor-command.file.part-package.file-extension";
    static final String PART_PACKAGE_FORMAT_VERSION = "cubism.editor-command.file.part-package.format-version";
    static final String PART_PACKAGE_APP_CURRENT_EDIT_MODE =
            "cubism.editor-command.file.part-package.app-current-edit-mode";
    static final String PART_PACKAGE_APP_RESET_TEXTURE_INPUT =
            "cubism.editor-command.file.part-package.app-reset-texture-input";
    static final String PART_PACKAGE_EDIT_MODE_MAIN = "cubism.editor-command.file.part-package.edit-mode-main";
    static final String PART_PACKAGE_EDIT_MODE_SELECTOR = "cubism.editor-command.file.part-package.edit-mode-selector";
    static final String PART_PACKAGE_SELECTOR_SELECTED_OBJECTS =
            "cubism.editor-command.file.part-package.selector-selected-objects";
    static final String PART_PACKAGE_SELECTOR_CLEAR = "cubism.editor-command.file.part-package.selector-clear";
    static final String PART_PACKAGE_SELECTOR_ADD = "cubism.editor-command.file.part-package.selector-add";
    static final String PART_PACKAGE_PART_SOURCE = "cubism.editor-command.file.part-package.part-source";
    static final String PART_PACKAGE_PART_ALL_DESCENDANTS =
            "cubism.editor-command.file.part-package.part-all-descendants";
    static final String PART_PACKAGE_DATA_CLASS = "cubism.editor-command.file.part-package.data-class";
    static final String PART_PACKAGE_DATA_COMPANION = "cubism.editor-command.file.part-package.data-companion";
    static final String PART_PACKAGE_DATA_COPY_OBJECTS = "cubism.editor-command.file.part-package.data-copy-objects";
    static final String PART_PACKAGE_DATA_PARAMS_COPIED = "cubism.editor-command.file.part-package.data-params-copied";
    static final String PART_PACKAGE_DATA_TARGET_DEFORMERS =
            "cubism.editor-command.file.part-package.data-target-deformers";
    static final String PART_PACKAGE_DATA_PARAMS_DEFORMERS =
            "cubism.editor-command.file.part-package.data-params-deformers";
    static final String PART_PACKAGE_DATA_MODEL_IMAGES = "cubism.editor-command.file.part-package.data-model-images";
    static final String PART_PACKAGE_DATA_RAW_IMAGES = "cubism.editor-command.file.part-package.data-raw-images";
    static final String PART_PACKAGE_DATA_TEXTURE_ATLASES =
            "cubism.editor-command.file.part-package.data-texture-atlases";
    static final String PART_PACKAGE_DATA_BRUSHES = "cubism.editor-command.file.part-package.data-brushes";
    static final String PART_PACKAGE_COMPANION_EXPORT = "cubism.editor-command.file.part-package.companion-export";
    static final String PART_PACKAGE_COMPANION_IMPORT = "cubism.editor-command.file.part-package.companion-import";
    static final String PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE =
            "cubism.editor-command.file.part-package.clipboard-context-create";
    static final String PART_PACKAGE_SERIALIZER_INSTANCE =
            "cubism.editor-command.file.part-package.serializer-instance";
    static final String PART_PACKAGE_SERIALIZER_COMPRESS_FAST =
            "cubism.editor-command.file.part-package.serializer-compress-fast";
    static final String PART_PACKAGE_SERIALIZER_WRITE_FILE =
            "cubism.editor-command.file.part-package.serializer-write-file";
    static final String PART_PACKAGE_SERIALIZER_READ_FILE =
            "cubism.editor-command.file.part-package.serializer-read-file";
    static final String PART_PACKAGE_ARCHIVE_READER_CREATE =
            "cubism.editor-command.file.part-package.archive-reader-create";
    static final String PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG =
            "cubism.editor-command.file.part-package.archive-reader-first-by-tag";
    static final String PART_PACKAGE_ARCHIVE_READER_CLOSE =
            "cubism.editor-command.file.part-package.archive-reader-close";
    static final String PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE =
            "cubism.editor-command.file.part-package.archive-format-instance";
    static final String PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML =
            "cubism.editor-command.file.part-package.archive-format-tag-main-xml";
    static final String PART_PACKAGE_SERIALIZE_DEF_INSTANCE =
            "cubism.editor-command.file.part-package.serialize-def-instance";
    static final String PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY =
            "cubism.editor-command.file.part-package.serialize-def-version-key";

    static final long MAX_PART_PACKAGE_BYTES = 256L * 1024L * 1024L;
    private static final String PART_PACKAGE_EXPORT_LABEL = "Cubism part package export";
    private static final String PART_PACKAGE_IMPORT_LABEL = "Cubism part package import";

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
    private static final String DEFAULT_TEMPLATE_BASE_NAME = "template";
    private static final String TEMPLATE_THUMBNAIL_FILE = "thumbnail.png";

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver editorModelResolver;
    private final String appInstanceAlias;
    private final ActiveSceneContextResolver sceneContext;
    private final EditorAuthoringWriter authoringWriter;
    private final Consumer<File> templateApplier;
    private final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter;
    private final MotionImportIo motionImportIo;
    private final java.util.function.Supplier<AnimationResourceLifecycleEvents>
            animationResourceLifecycleEventsSupplier;

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias) {
        this(resolver, editorModelResolver, appInstanceAlias, null, null, (Consumer<
                        NativeModelTemplateBridge.ExportTarget>)
                null);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, editorModelResolver, appInstanceAlias, authoringWriter, null, (Consumer<
                        NativeModelTemplateBridge.ExportTarget>)
                null);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                authoringWriter,
                templateApplier,
                null,
                MotionImportIo.FILE_SYSTEM);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier,
            final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                authoringWriter,
                templateApplier,
                templateExporter,
                MotionImportIo.FILE_SYSTEM);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier,
            final MotionImportIo motionImportIo) {
        this(resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier, null, motionImportIo);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier,
            final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final MotionImportIo motionImportIo) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                authoringWriter,
                templateApplier,
                templateExporter,
                motionImportIo,
                null);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier,
            final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final MotionImportIo motionImportIo,
            final java.util.function.Supplier<AnimationResourceLifecycleEvents>
                    animationResourceLifecycleEventsSupplier) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.editorModelResolver = editorModelResolver;
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
        this.sceneContext = new ActiveSceneContextResolver(this.resolver, this.appInstanceAlias);
        this.authoringWriter = authoringWriter;
        this.motionImportIo = Objects.requireNonNull(motionImportIo, "motionImportIo");
        this.animationResourceLifecycleEventsSupplier = animationResourceLifecycleEventsSupplier == null
                ? () -> null
                : animationResourceLifecycleEventsSupplier;
        this.templateApplier = templateApplier == null
                ? file -> {
                    throw new UnsupportedOperationException("Native Model Template service is unavailable");
                }
                : templateApplier;
        this.templateExporter = templateExporter == null
                ? target -> {
                    throw new UnsupportedOperationException("Native Model Template service is unavailable");
                }
                : templateExporter;
    }

    EditorCommandResult exportCollectedAnimation(final ResolvedEditorFileCommand command) {
        return new CollectedAnimationExporter(resolver, appInstanceAlias).export(command);
    }

    CollectedAnimationExporter.CollectedAnimationStaging prepareCollectedAnimationOnEdt(
            final ResolvedEditorFileCommand command) {
        return new CollectedAnimationExporter(resolver, appInstanceAlias).prepareOnEdt(command);
    }

    EditorCommandResult exportCollectedAnimationOffEdt(
            final ResolvedEditorFileCommand command,
            final CollectedAnimationExporter.CollectedAnimationStaging staging) {
        return new CollectedAnimationExporter(resolver, appInstanceAlias).executeOffEdt(command, staging);
    }

    EditorCommandResult exportModelPartPackage(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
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
        final Object serializer = resolver.readStaticField(PART_PACKAGE_SERIALIZER_INSTANCE);
        final Object compressFast = resolver.readStaticField(PART_PACKAGE_SERIALIZER_COMPRESS_FAST);
        final Object companion = resolver.readStaticField(PART_PACKAGE_DATA_COMPANION);
        if (serializer == null || compressFast == null || companion == null) {
            return unavailable(command);
        }
        final record PartPackageExportStage(EditorCommandResult earlyResult, Object exportData) {}
        final PartPackageExportStage staged = EdtDispatch.call(PART_PACKAGE_EXPORT_LABEL, () -> {
            final Object app = resolver.invokeStatic(appInstanceAlias);
            if (app == null) return new PartPackageExportStage(unavailable(command), null);
            final Object editMode = resolver.invoke(PART_PACKAGE_APP_CURRENT_EDIT_MODE, app);
            if (!resolver.isInstance(PART_PACKAGE_EDIT_MODE_MAIN, editMode)) {
                return new PartPackageExportStage(invalidState(command), null);
            }
            final Object modelSource = activeModelSource();
            if (modelSource == null) return new PartPackageExportStage(invalidState(command), null);
            final Object rawParts = resolver.invoke(MODEL_ALL_PARTS, modelSource);
            if (!(rawParts instanceof List<?> allParts)) return new PartPackageExportStage(failed(command), null);
            final Map<String, Object> partsById = new LinkedHashMap<>();
            for (Object part : allParts) {
                final Object id = resolver.invoke(OBJECT_GET_ID, part);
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
                if (options.includeDescendants() && resolver.isInstance(PART_PACKAGE_PART_SOURCE, part)) {
                    final Object rawDesc = resolver.invoke(PART_PACKAGE_PART_ALL_DESCENDANTS, part, Boolean.TRUE);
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
            final Object exportData = resolver.invoke(
                    PART_PACKAGE_COMPANION_EXPORT, companion, editMode, modelSource, new ArrayList<>(targets));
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
            final Object written = resolver.invoke(
                    PART_PACKAGE_SERIALIZER_WRITE_FILE,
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
        if (!admit(command)) return rejected(command);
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
        final Object serializer = resolver.readStaticField(PART_PACKAGE_SERIALIZER_INSTANCE);
        final Object companion = resolver.readStaticField(PART_PACKAGE_DATA_COMPANION);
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
            deserialized = resolver.invoke(
                    PART_PACKAGE_SERIALIZER_READ_FILE,
                    serializer,
                    command.file().toFile(),
                    new HashMap<String, Object>(),
                    hostBuildVersion,
                    Boolean.FALSE);
        } catch (RuntimeException failure) {
            return failed(command);
        }
        if (!resolver.isInstance(PART_PACKAGE_DATA_CLASS, deserialized)) {
            return rejected(command);
        }
        return EdtDispatch.call(PART_PACKAGE_IMPORT_LABEL, () -> {
            final Object app = resolver.invokeStatic(appInstanceAlias);
            if (app == null) return unavailable(command);
            final Object editMode = resolver.invoke(PART_PACKAGE_APP_CURRENT_EDIT_MODE, app);
            if (!resolver.isInstance(PART_PACKAGE_EDIT_MODE_MAIN, editMode)) {
                return invalidState(command);
            }
            final Object modelSource = activeModelSource();
            if (modelSource == null) return invalidState(command);
            if (options.conflictPolicy() == EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT
                    && hasPartPackageIdConflict(modelSource, deserialized)) {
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
            final Object clipboardContext = resolver.construct(PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE);
            if (clipboardContext == null) {
                return failed(command);
            }
            Object selector = null;
            List<Object> priorSelection = null;
            if (targetParentPart != null) {
                if (!hasPartPackageSelectionSelectors()) {
                    return unavailable(command);
                }
                selector = resolver.invoke(PART_PACKAGE_EDIT_MODE_SELECTOR, editMode);
                if (selector == null) {
                    return failed(command);
                }
                final Object selected = resolver.invoke(PART_PACKAGE_SELECTOR_SELECTED_OBJECTS, selector);
                priorSelection = snapshotSelection(selected);
                if (priorSelection == null) {
                    return failed(command);
                }
                resolver.invoke(PART_PACKAGE_SELECTOR_CLEAR, selector);
                resolver.invoke(PART_PACKAGE_SELECTOR_ADD, selector, targetParentPart, 0);
            }
            try {
                // PartExportData$a.a(...) natively wraps all merged parts, deformers, parameters,
                // textures, and brushes inside one GroupUndo transaction via editMode.beginEdit(...).
                resolver.invoke(
                        PART_PACKAGE_COMPANION_IMPORT,
                        companion,
                        editMode,
                        modelSource,
                        deserialized,
                        clipboardContext);
                resolver.invoke(PART_PACKAGE_APP_RESET_TEXTURE_INPUT, app);
                return executed(command);
            } finally {
                if (selector != null && priorSelection != null) {
                    try {
                        resolver.invoke(PART_PACKAGE_SELECTOR_CLEAR, selector);
                        for (Object item : priorSelection) {
                            resolver.invoke(PART_PACKAGE_SELECTOR_ADD, selector, item, 0);
                        }
                    } catch (RuntimeException ignored) {
                        // Best-effort selection restoration after native import.
                    }
                }
            }
        });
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
        final Object serializer = resolver.readStaticField(PART_PACKAGE_SERIALIZER_INSTANCE);
        if (serializer == null) {
            throw new UnsupportedOperationException("Part package serializer instance is unavailable.");
        }
        final long fileBuildVersion = readPartPackageFormatBuildVersion(file);
        final boolean compatible = fileBuildVersion >= 0L && fileBuildVersion <= hostBuildVersion.longValue();
        if (!compatible) {
            return new PartPackageSummary(
                    fileBuildVersion, hostBuildVersion, false, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of());
        }
        final Object deserialized = resolver.invoke(
                PART_PACKAGE_SERIALIZER_READ_FILE,
                serializer,
                file.toFile(),
                new HashMap<String, Object>(),
                hostBuildVersion,
                Boolean.FALSE);
        if (!resolver.isInstance(PART_PACKAGE_DATA_CLASS, deserialized)) {
            throw new IllegalArgumentException("File does not contain a valid Cubism PartExportData payload.");
        }
        return summarizePartExportData(deserialized, fileBuildVersion, hostBuildVersion);
    }

    private PartPackageSummary summarizePartExportData(
            final Object exportData, final long fileBuildVersion, final int hostBuildVersion) {
        final List<?> copyObjects = asList(resolver.invoke(PART_PACKAGE_DATA_COPY_OBJECTS, exportData));
        final List<?> paramsCopied = asList(resolver.invoke(PART_PACKAGE_DATA_PARAMS_COPIED, exportData));
        final List<?> targetDeformers = asList(resolver.invoke(PART_PACKAGE_DATA_TARGET_DEFORMERS, exportData));
        final List<?> paramsDeformers = asList(resolver.invoke(PART_PACKAGE_DATA_PARAMS_DEFORMERS, exportData));
        final int modelImageCount = mapSize(resolver.invoke(PART_PACKAGE_DATA_MODEL_IMAGES, exportData));
        final int rawImageCount = mapSize(resolver.invoke(PART_PACKAGE_DATA_RAW_IMAGES, exportData));
        final int textureAtlasCount = mapSize(resolver.invoke(PART_PACKAGE_DATA_TEXTURE_ATLASES, exportData));
        final int brushCount =
                asList(resolver.invoke(PART_PACKAGE_DATA_BRUSHES, exportData)).size();

        final java.util.LinkedHashSet<PartId> partIds = new java.util.LinkedHashSet<>();
        int partCount = 0;
        for (Object obj : copyObjects) {
            if (resolver.isInstance(PART_PACKAGE_PART_SOURCE, obj)) {
                partCount++;
                final Object id = resolver.invoke(OBJECT_GET_ID, obj);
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
            final Object id = resolver.invoke(PARAM_GET_ID, param);
            if (id != null && !id.toString().isBlank()) {
                out.add(id.toString());
            }
        }
    }

    private boolean hasPartPackageIdConflict(final Object modelSource, final Object exportData) {
        final java.util.HashSet<String> existingPartIds = new java.util.HashSet<>();
        final Object rawParts = resolver.invoke(MODEL_ALL_PARTS, modelSource);
        if (rawParts instanceof List<?> parts) {
            for (Object part : parts) {
                final Object id = resolver.invoke(OBJECT_GET_ID, part);
                if (id != null) existingPartIds.add(id.toString());
            }
        }
        for (Object obj : asList(resolver.invoke(PART_PACKAGE_DATA_COPY_OBJECTS, exportData))) {
            if (resolver.isInstance(PART_PACKAGE_PART_SOURCE, obj)) {
                final Object id = resolver.invoke(OBJECT_GET_ID, obj);
                if (id != null && existingPartIds.contains(id.toString())) {
                    return true;
                }
            }
        }
        final java.util.HashSet<String> existingParamIds = new java.util.HashSet<>();
        final Object rawParams = resolver.invoke(MODEL_ALL_PARAMETERS, modelSource);
        if (rawParams instanceof List<?> params) {
            for (Object param : params) {
                final Object id = resolver.invoke(PARAM_GET_ID, param);
                if (id != null) existingParamIds.add(id.toString());
            }
        }
        final java.util.LinkedHashSet<String> incomingParams = new java.util.LinkedHashSet<>();
        collectParameterIds(asList(resolver.invoke(PART_PACKAGE_DATA_PARAMS_COPIED, exportData)), incomingParams);
        collectParameterIds(asList(resolver.invoke(PART_PACKAGE_DATA_PARAMS_DEFORMERS, exportData)), incomingParams);
        for (String paramId : incomingParams) {
            if (existingParamIds.contains(paramId)) {
                return true;
            }
        }
        return false;
    }

    private Object findPartById(final Object modelSource, final String partId) {
        final Object rawParts = resolver.invoke(MODEL_ALL_PARTS, modelSource);
        if (!(rawParts instanceof List<?> parts)) {
            return null;
        }
        for (Object part : parts) {
            final Object id = resolver.invoke(OBJECT_GET_ID, part);
            if (id != null && partId.equals(id.toString())) {
                return part;
            }
        }
        return null;
    }

    private String resolvePartPackageExtension() {
        final Object constants = resolver.readStaticField(PART_PACKAGE_CONSTANTS_INSTANCE);
        if (constants == null) return null;
        final Object ext = resolver.invoke(PART_PACKAGE_FILE_EXTENSION, constants);
        return ext == null ? null : ext.toString().toLowerCase(Locale.ROOT);
    }

    private Integer resolveHostFormatBuildVersion() {
        final Object constants = resolver.readStaticField(PART_PACKAGE_CONSTANTS_INSTANCE);
        if (constants == null) return null;
        final Object ver = resolver.invoke(PART_PACKAGE_FORMAT_VERSION, constants);
        return ver instanceof Number number ? number.intValue() : null;
    }

    private long readPartPackageFormatBuildVersion(final Path file) {
        if (!hasAll(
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
            final Object archiveFormat = resolver.readStaticField(PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE);
            if (archiveFormat == null) return -1L;
            final Object rawTag = resolver.invoke(PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML, archiveFormat);
            if (!(rawTag instanceof String mainXmlTag) || mainXmlTag.isBlank()) return -1L;

            final Object serializeDef = resolver.readStaticField(PART_PACKAGE_SERIALIZE_DEF_INSTANCE);
            if (serializeDef == null) return -1L;
            final Object rawKey = resolver.invoke(PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY, serializeDef);
            if (!(rawKey instanceof String attrKey) || attrKey.isBlank()) return -1L;

            archiveReader = resolver.construct(PART_PACKAGE_ARCHIVE_READER_CREATE, file.toFile());
            if (archiveReader == null) return -1L;
            final Object rawXml = resolver.invoke(PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG, archiveReader, mainXmlTag);
            if (!(rawXml instanceof byte[] xmlBytes) || xmlBytes.length == 0) return -1L;
            return parseXmlRootBuildVersion(xmlBytes, attrKey);
        } catch (RuntimeException ignored) {
            return -1L;
        } finally {
            if (archiveReader != null) {
                try {
                    resolver.invoke(PART_PACKAGE_ARCHIVE_READER_CLOSE, archiveReader);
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
        return hasAll(
                PART_PACKAGE_EDIT_MODE_SELECTOR,
                PART_PACKAGE_SELECTOR_SELECTED_OBJECTS,
                PART_PACKAGE_SELECTOR_CLEAR,
                PART_PACKAGE_SELECTOR_ADD);
    }

    private boolean hasPartPackageExportSelectors() {
        return hasAll(
                appInstanceAlias,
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

    private boolean hasPartPackageImportSelectors() {
        return hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARTS,
                MODEL_ALL_PARAMETERS,
                OBJECT_GET_ID,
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
                PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                PART_PACKAGE_COMPANION_IMPORT,
                PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE,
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

    private boolean hasPartPackageInspectSelectors() {
        return hasAll(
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

    private static int mapSize(final Object value) {
        return value instanceof Map<?, ?> map ? map.size() : 0;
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
        if (!sceneContext.hasSceneContentAliases()
                || !hasAll(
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
                        ANIMATION_CONTENT_ADD_SCENE,
                        ANIMATION_CONTENT_SCENE_DOCS,
                        ANIMATION_CONTENT_DELETE_SCENE,
                        ANIMATION_CONTENT_COMPLETE_PACK,
                        COMPLETE_PACK_UPDATE_MANAGER,
                        UPDATE_MANAGER_UPDATE_SCENE,
                        ANIMATION_CONTENT_UPDATE_LAST_MODIFIED)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object content = sceneContext.animationContent(sceneDoc);
        if (content == null) return invalidState(command);
        final Object importer = resolver.readStaticField(IMPORT_SCENE_INSTANCE);
        final Object serializer = resolver.readStaticField(SERIALIZE_INSTANCE);
        final Object newGuidMode = resolver.readStaticField(COPY_PARAM_MODE_NEW_GUID);
        if (importer == null || serializer == null || newGuidMode == null) {
            return unavailable(command);
        }
        final List<Object> sourceScenes;
        try {
            final Object xmlDoc = resolver.invoke(
                    SERIALIZE_GET_XML_FROM_FILE, serializer, command.file().toFile());
            if (xmlDoc == null) {
                return failed(command);
            }
            final Object deserialized = resolver.invoke(SERIALIZE_READ_XML, serializer, xmlDoc, new HashMap<>());
            if (deserialized == null || !resolver.isInstance(ANIMATION_CLASS, deserialized)) {
                return failed(command);
            }
            final Object rawScenes = resolver.invoke(ANIMATION_SCENES, deserialized);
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
        final List<Object> copiedScenes = new ArrayList<>(sourceScenes.size());
        try {
            for (final Object sourceScene : sourceScenes) {
                resolver.invoke(IMPORT_SCENE_REBIND_RESOURCES, importer, sourceScene, content);
                final Object copyParam = resolver.construct(COPY_PARAM_CREATE, newGuidMode, Boolean.FALSE);
                if (copyParam == null) {
                    return failed(command);
                }
                final Object copyCallback = resolver.createFunctionalArgumentProxy(
                        COPY_PARAM_DRIVE,
                        0,
                        ignored -> resolver.invoke(SCENE_SOURCE_DEEP_COPY, sourceScene, copyParam));
                final Object copiedScene = resolver.invoke(COPY_PARAM_DRIVE, copyParam, copyCallback);
                if (copiedScene == null) {
                    return failed(command);
                }
                copiedScenes.add(copiedScene);
            }
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final Set<Object> existingSceneDocs = snapshotSceneDocs(content);
        try {
            for (final Object copiedScene : copiedScenes) {
                resolver.invoke(ANIMATION_CONTENT_ADD_SCENE, content, copiedScene, Boolean.FALSE);
            }
            final Object completePack = resolver.invoke(ANIMATION_CONTENT_COMPLETE_PACK, content);
            if (completePack != null) {
                final Object updateManager = resolver.invoke(COMPLETE_PACK_UPDATE_MANAGER, completePack);
                if (updateManager != null) {
                    resolver.invoke(UPDATE_MANAGER_UPDATE_SCENE, updateManager, content);
                }
            }
            resolver.invoke(ANIMATION_CONTENT_UPDATE_LAST_MODIFIED, content);
            return executed(command);
        } catch (RuntimeException failure) {
            rollbackAddedSceneDocs(content, existingSceneDocs);
            return failed(command);
        }
    }

    private Set<Object> snapshotSceneDocs(final Object content) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = resolver.invoke(ANIMATION_CONTENT_SCENE_DOCS, content);
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    private void rollbackAddedSceneDocs(final Object content, final Set<Object> existingSceneDocs) {
        try {
            final Object rawDocs = resolver.invoke(ANIMATION_CONTENT_SCENE_DOCS, content);
            if (!(rawDocs instanceof List<?> currentDocs)) {
                return;
            }
            final List<Object> addedDocs = new ArrayList<>();
            for (final Object doc : currentDocs) {
                if (doc != null && !existingSceneDocs.contains(doc)) {
                    addedDocs.add(doc);
                }
            }
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                resolver.invoke(ANIMATION_CONTENT_DELETE_SCENE, content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    EditorCommandResult exportAsTemplate(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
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
            templateExporter.accept(target);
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
        final EditorMocExportAccess access = new EditorMocExportAccess(editorModelResolver);
        final CubismMocExport export = access.exportMoc(baseName, mocFileName, source, currentModel, settings);
        final EditorMocExportBundleLayout layout =
                EditorMocExportBundleLayout.fromExport(baseName, mocFileName, export);
        final Map<Path, byte[]> outputs = new LinkedHashMap<>();
        outputs.put(command.file(), export.moc3());
        final List<CubismExportTexture> textures = export.textures();
        final List<String> texturePaths = layout.texturePaths();
        try {
            final byte[][] encodedTextures = encodeTexturesPng(textures);
            for (int i = 0; i < textures.size(); i++) {
                final Path textureFile = EditorMocExportBundleLayout.resolve(bundleRoot, texturePaths.get(i));
                outputs.put(textureFile, encodedTextures[i]);
            }
        } catch (IOException failure) {
            return failed(command);
        }
        layout.companionJsonFiles(export)
                .forEach((relativePath, json) -> outputs.put(
                        EditorMocExportBundleLayout.resolve(bundleRoot, relativePath),
                        json.getBytes(StandardCharsets.UTF_8)));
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
        if (!sceneContext.hasSceneAnimationAliases()
                || !hasAll(
                        ANIMATION_CURRENT_SCENE,
                        SCENE_ALL_TRACKS,
                        TRACK_MOTION_EXPORTABLE,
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
        final Object modelTrack = resolveMotionExportableTrack(motionOptions.targetTrack());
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

    EditorCommandResult importMotion(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        final boolean hasCallbackImporter =
                hasAll(MOTION_IMPORT_CALLBACK, MOTION_IMPORT_CALLBACK_VERSION, MOTION_IMPORT_CALLBACK_ERROR);
        if (!sceneContext.hasSceneAnimationAliases()
                || !hasAll(
                        ANIMATION_CURRENT_SCENE,
                        SCENE_ALL_TRACKS,
                        TRACK_MOTION_EXPORTABLE,
                        MOTION_IMPORTER_INSTANCE,
                        MOTION_IMPORT_JSON,
                        MOTION_IMPORT_RESULT_DURATION,
                        MOTION_IMPORT_RESULT_BEZIER_RESTRICTED)) {
            return unavailable(command);
        }
        final Path sourcePath = command.file();
        if (sourcePath == null || !Files.isRegularFile(sourcePath)) {
            return rejected(command);
        }
        final Path fileName = sourcePath.getFileName();
        final String lowerFileName = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        final boolean isMtn = lowerFileName.endsWith(".mtn");
        final boolean isJson = lowerFileName.endsWith(".json");
        if (!isMtn && !isJson) {
            return rejected(command);
        }
        final long fileSize;
        try {
            fileSize = Files.size(sourcePath);
        } catch (IOException failure) {
            return failed(command);
        }
        if (fileSize <= 0L || fileSize > MAX_MOTION_IMPORT_BYTES) {
            return rejected(command);
        }

        final EditorMotionImportOptions importOptions =
                command.options().orElse(null) instanceof EditorMotionImportOptions explicit
                        ? explicit
                        : EditorMotionImportOptions.defaults();
        final EditorModelTrackTarget targetTrack = importOptions.targetTrack();

        // Phase 1 (short EDT): refuse before a worker thread spends up to MAX_MOTION_IMPORT_BYTES
        // reading, normalizing, and preflighting a source that has nowhere to land.
        if (!EdtDispatch.call(
                MOTION_IMPORT_SCENE_CHECK_LABEL,
                () -> activeSceneDocument() != null && resolveMotionExportableTrack(targetTrack) != null)) {
            return invalidState(command);
        }

        Path temporaryMotionFile = null;
        try {
            // Phase 2 (calling worker thread): one forward read of the source feeds either the
            // .mtn normalization into a temporary .motion3.json or the single-pass .json preflight.
            final File hostInputFile;
            if (isMtn) {
                final String mtnText = readMotionSource(sourcePath, fileSize);
                final MtnMotionNormalizer.NormalizedMotion normalized =
                        MtnMotionNormalizer.normalize(mtnText, importOptions.mtnSimplificationThreshold());
                temporaryMotionFile = motionImportIo.writeTemporaryMotion(normalized.motion3Json());
                hostInputFile = temporaryMotionFile.toFile();
            } else {
                final MotionJsonPreflight preflight;
                try (Reader source = motionImportIo.openSource(sourcePath)) {
                    preflight = preflightMotionJson(source);
                }
                if (!preflight.validSyntax()) {
                    return failed(command);
                }
                if (!hasCallbackImporter
                        && importOptions.versionMismatchPolicy()
                                == EditorMotionImportOptions.VersionMismatchPolicy.REJECT
                        && (!preflight.hasIntegerVersion() || preflight.version() != SUPPORTED_MOTION3_VERSION)) {
                    return failed(command);
                }
                hostInputFile = sourcePath.toFile();
            }

            // Phase 3 (short EDT): re-verify the scene and target track that the user may have
            // switched or closed while the worker prepared, then run the native import.
            return EdtDispatch.call(
                    MOTION_IMPORT_HOST_LABEL,
                    () -> importPreparedMotionOnEdt(
                            command, hostInputFile, importOptions, hasCallbackImporter, targetTrack));
        } catch (IllegalArgumentException | IOException failure) {
            return failed(command);
        } finally {
            if (temporaryMotionFile != null) {
                motionImportIo.discardTemporaryMotion(temporaryMotionFile);
            }
        }
    }

    /**
     * Runs the native {@code MOTION_IMPORT_JSON} call for an already prepared source on the EDT,
     * re-validating the active scene document and target track that the worker-side preparation
     * may have outlived.
     */
    private EditorCommandResult importPreparedMotionOnEdt(
            final ResolvedEditorFileCommand command,
            final File hostInputFile,
            final EditorMotionImportOptions importOptions,
            final boolean hasCallbackImporter,
            final EditorModelTrackTarget targetTrack) {
        final Object modelTrack = resolveMotionExportableTrack(targetTrack);
        if (modelTrack == null) return invalidState(command);
        final Object importer = resolver.readStaticField(MOTION_IMPORTER_INSTANCE);
        if (importer == null) {
            return failed(command);
        }
        final Object rawResult;
        if (hasCallbackImporter) {
            final MotionImportCallbackState callbackState = new MotionImportCallbackState(
                    importOptions.versionMismatchPolicy() == EditorMotionImportOptions.VersionMismatchPolicy.ALLOW);
            final Object callbackProxy = createMotionImportCallbackProxy(callbackState);
            rawResult = resolver.invoke(
                    MOTION_IMPORT_JSON,
                    importer,
                    modelTrack,
                    hostInputFile,
                    importOptions.overwriteExistingKeyframes(),
                    callbackProxy);
            if (callbackState.parseFailed || callbackState.versionRejected) {
                return failed(command);
            }
        } else {
            rawResult = resolver.invoke(
                    MOTION_IMPORT_JSON,
                    importer,
                    modelTrack,
                    hostInputFile,
                    importOptions.overwriteExistingKeyframes());
        }
        if (rawResult == null) {
            return failed(command);
        }
        final Object rawDuration = resolver.invoke(MOTION_IMPORT_RESULT_DURATION, rawResult);
        if (!(rawDuration instanceof Number duration) || !Double.isFinite(duration.doubleValue())) {
            return failed(command);
        }
        return executed(command);
    }

    /** Reads one motion source as UTF-8 text, sized from the already admitted file length. */
    private String readMotionSource(final Path sourcePath, final long fileSize) throws IOException {
        final StringBuilder text = new StringBuilder((int) Math.min(fileSize, MAX_MOTION_IMPORT_BYTES));
        final char[] buffer = new char[MOTION_IMPORT_READ_CHUNK];
        try (Reader source = motionImportIo.openSource(sourcePath)) {
            int read;
            while ((read = source.read(buffer)) >= 0) {
                text.append(buffer, 0, read);
            }
        }
        return text.toString();
    }

    private Object createMotionImportCallbackProxy(final MotionImportCallbackState state) {
        final StaticSelector callbackSelector = resolver.verifiedSelector(MOTION_IMPORT_CALLBACK);
        final StaticSelector versionSelector = resolver.verifiedSelector(MOTION_IMPORT_CALLBACK_VERSION);
        final StaticSelector errorSelector = resolver.verifiedSelector(MOTION_IMPORT_CALLBACK_ERROR);
        final ClassLoader hostLoader = resolver.hostClassLoader();
        final Class<?> callbackInterface;
        try {
            callbackInterface =
                    hostLoader.loadClass(callbackSelector.ownerInternalName().replace('/', '.'));
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException("Verified motion import callback interface could not be loaded", failure);
        }
        final String versionMethodName = versionSelector.memberName();
        final String errorMethodName = errorSelector.memberName();
        return Proxy.newProxyInstance(hostLoader, new Class<?>[] {callbackInterface}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "TurboismMotionImportCallbackProxy";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (args == null || args.length == 0 ? null : args[0]);
                    default -> null;
                };
            }
            final int argCount = args == null ? 0 : args.length;
            if (method.getName().equals(versionMethodName) && argCount == 3) {
                state.versionMismatchObserved = true;
                if (!state.allowVersionMismatch) {
                    state.versionRejected = true;
                    return Boolean.FALSE;
                }
                return Boolean.TRUE;
            }
            if (method.getName().equals(errorMethodName) && argCount == 1) {
                state.parseFailed = true;
                return null;
            }
            return null;
        });
    }

    /**
     * Single forward pass over one {@code .motion3.json} source: validates the top-level object
     * shape and nesting bound and extracts the top-level {@code Version} integer that the mismatch
     * policy compares, so the source is read once instead of being materialized and scanned twice.
     *
     * @param source UTF-8 text stream of the candidate motion document; the caller closes it
     * @return the preflight verdict, invalid as soon as the structure breaks
     * @throws IOException when the stream cannot be decoded
     */
    static MotionJsonPreflight preflightMotionJson(final Reader source) throws IOException {
        final MotionJsonScan scan = new MotionJsonScan();
        final char[] buffer = new char[MOTION_IMPORT_READ_CHUNK];
        int read;
        while ((read = source.read(buffer)) >= 0) {
            for (int index = 0; index < read; index++) {
                if (!scan.accept(buffer[index])) {
                    return MotionJsonPreflight.invalid();
                }
            }
        }
        return scan.result();
    }

    /**
     * Fused validity and {@code Version} scan behind {@link #preflightMotionJson(Reader)}: one
     * traversal keeps the former balance/depth rules and the former top-level field lookahead that
     * used to run as a second pass over the same characters.
     */
    private static final class MotionJsonScan {
        private static final int IDLE = 0;
        private static final int AWAIT_COLON = 1;
        private static final int AWAIT_VALUE = 2;
        private static final String VERSION_FIELD = "Version";

        private final StringBuilder field = new StringBuilder(32);
        private final StringBuilder value = new StringBuilder(12);
        private int depth;
        private boolean inString;
        private boolean escaped;
        private boolean sawObjectStart;
        private boolean validSyntax = true;
        private boolean capturingField;
        private int versionState = IDLE;
        private boolean versionResolved;
        private boolean hasIntegerVersion;
        private int version;

        /**
         * Consumes one character of the source.
         *
         * @param c next character in the stream
         * @return {@code false} once the top-level structure is known to be invalid
         */
        boolean accept(final char c) {
            if (versionState != IDLE && !inString) {
                advanceVersion(c);
            }
            if (inString) {
                if (escaped) {
                    if (capturingField) field.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    if (capturingField) field.append(c);
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                    closeField();
                } else if (capturingField) {
                    field.append(c);
                }
                return validSyntax;
            }
            switch (c) {
                case '"' -> {
                    inString = true;
                    capturingField = depth == 1 && !versionResolved;
                    if (capturingField) field.setLength(0);
                }
                case '{', '[' -> {
                    if (depth == 0) {
                        if (c != '{' || sawObjectStart) return invalidate();
                        sawObjectStart = true;
                    }
                    depth++;
                    if (depth > MAX_MOTION_JSON_DEPTH) return invalidate();
                }
                case '}', ']' -> {
                    depth--;
                    if (depth < 0) return invalidate();
                }
                default -> {
                    if (depth == 0 && !Character.isWhitespace(c)) return invalidate();
                }
            }
            return validSyntax;
        }

        /** @return the preflight verdict for everything consumed so far */
        MotionJsonPreflight result() {
            if (!validSyntax || inString || depth != 0 || !sawObjectStart) {
                return MotionJsonPreflight.invalid();
            }
            return hasIntegerVersion
                    ? new MotionJsonPreflight(true, true, version)
                    : new MotionJsonPreflight(true, false, 0);
        }

        private boolean invalidate() {
            validSyntax = false;
            return false;
        }

        private void closeField() {
            final boolean candidate = capturingField;
            capturingField = false;
            if (!candidate || versionResolved) return;
            if (VERSION_FIELD.contentEquals(field)) {
                versionState = AWAIT_COLON;
            }
        }

        private void advanceVersion(final char c) {
            switch (versionState) {
                case AWAIT_COLON -> {
                    if (c == ':') {
                        versionState = AWAIT_VALUE;
                    } else if (!Character.isWhitespace(c)) {
                        // Not a key separator: the previous scan kept looking for a later
                        // top-level "Version" string instead of giving up.
                        versionState = IDLE;
                    }
                }
                case AWAIT_VALUE -> {
                    if (value.isEmpty()) {
                        if (Character.isWhitespace(c)) return;
                        if (c == '-' || c == '+' || Character.isDigit(c)) {
                            value.append(c);
                            return;
                        }
                        resolveVersion(false);
                    } else if (Character.isDigit(c)) {
                        value.append(c);
                    } else if (c == ',' || c == '}' || Character.isWhitespace(c)) {
                        resolveVersion(true);
                    } else {
                        resolveVersion(false);
                    }
                }
                default -> {}
            }
        }

        private void resolveVersion(final boolean parse) {
            versionResolved = true;
            versionState = IDLE;
            if (!parse) return;
            try {
                version = Integer.parseInt(value.toString());
                hasIntegerVersion = true;
            } catch (NumberFormatException ignored) {
                // A "Version" value that overflows an int is not an integer version.
                hasIntegerVersion = false;
            }
        }
    }

    /**
     * Worker-thread file I/O of one {@code IMPORT_MOTION} run: the source read, the normalized
     * temporary {@code .motion3.json}, and its removal. Routing every file-system touch of the
     * import through one port keeps them on the calling thread rather than the EDT, and lets a test
     * hold the exact boundary: how often the source is read, and whether the EDT can still run
     * work while that read is in flight.
     */
    interface MotionImportIo {

        /** File-system backed port used by production dispatch. */
        MotionImportIo FILE_SYSTEM = new MotionImportIo() {

            @Override
            public Reader openSource(final Path sourcePath) throws IOException {
                return Files.newBufferedReader(sourcePath, StandardCharsets.UTF_8);
            }

            @Override
            public Path writeTemporaryMotion(final String motion3Json) throws IOException {
                final Path temporary = Files.createTempFile("turboism-mtn-import-", ".motion3.json");
                try {
                    Files.writeString(temporary, motion3Json, StandardCharsets.UTF_8);
                    return temporary;
                } catch (IOException failure) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (IOException ignored) {
                        // The write failure is the reported cause; cleanup stays best-effort.
                    }
                    throw failure;
                }
            }

            @Override
            public void discardTemporaryMotion(final Path temporary) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Best-effort deterministic cleanup of normalized temporary motion file.
                }
            }
        };

        /**
         * Opens a {@code .mtn} or {@code .motion3.json} source as UTF-8 text.
         *
         * @param sourcePath the admitted source file
         * @return an open reader the caller closes
         * @throws IOException when the source cannot be opened or decoded
         */
        Reader openSource(Path sourcePath) throws IOException;

        /**
         * Writes a normalized motion document into a fresh temporary {@code .motion3.json}.
         *
         * <p>The caller deletes the returned file through {@link #discardTemporaryMotion(Path)}. A
         * failed write removes its own partial file before the failure propagates.</p>
         *
         * @param motion3Json the normalized Cubism 3 motion document
         * @return the temporary file the native importer reads
         * @throws IOException when the temporary file cannot be created or written
         */
        Path writeTemporaryMotion(String motion3Json) throws IOException;

        /**
         * Removes a temporary normalized motion file, ignoring a missing file and any failure.
         *
         * @param temporary the file returned by {@link #writeTemporaryMotion(String)}
         */
        void discardTemporaryMotion(Path temporary);
    }

    private static final class MotionImportCallbackState {
        final boolean allowVersionMismatch;
        boolean versionMismatchObserved;
        boolean versionRejected;
        boolean parseFailed;

        MotionImportCallbackState(final boolean allowVersionMismatch) {
            this.allowVersionMismatch = allowVersionMismatch;
        }
    }

    private record MotionJsonPreflight(boolean validSyntax, boolean hasIntegerVersion, int version) {
        static MotionJsonPreflight invalid() {
            return new MotionJsonPreflight(false, false, 0);
        }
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
        if (!sceneContext.hasSceneAnimationAliases()
                || !hasAll(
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
                || !EditorAnimationModelReplacementService.hasRequiredReplacementAliases(editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                editorModelResolver, authoringCoordinator(), animationResourceLifecycleEventsSupplier.get())) {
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
        if (!admit(command)) return rejected(command);
        if (!sceneContext.hasSceneAnimationAliases()
                || !hasAll(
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
                || !EditorAnimationModelReplacementService.hasRequiredRelinkAliases(editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        final Object ref = resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (ref == null || !resolver.isInstance(RESOURCE_FILE_BASE, ref)) return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                editorModelResolver, authoringCoordinator(), animationResourceLifecycleEventsSupplier.get())) {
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

    private EditorAuthoringTransactionCoordinator authoringCoordinator() {
        return authoringWriter == null ? null : authoringWriter.coordinator();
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
        if (!sceneContext.hasSceneDocumentAliases()
                || !hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_DURATION,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_FRAME_TIME_CREATE,
                        MEDIA_FRAME_TIME_SET,
                        MEDIA_RENDER_CTX_CREATE,
                        MEDIA_RENDER_CTX_DISPOSE,
                        MEDIA_RENDER_CTX_RENDER_FRAME,
                        MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE,
                        MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE,
                        MEDIA_IMAGE_UNPREMULTIPLY_APPLY,
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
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
        final Object imageUnpremultiply = resolver.readStaticField(MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE);
        if (imageUnpremultiply == null) return unavailable(command);
        final Object renderCtx = createRenderContext(
                sceneDoc,
                bounds.width(),
                bounds.height(),
                options.transparentBackground(),
                mediaProfile.renderContext());
        if (renderCtx == null) return failed(command);
        try {
            final Object frameTime = resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            final int outputFrameCount =
                    computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            Path firstFrame = null;
            int lastSceneFrame = Integer.MIN_VALUE;
            Path lastFrameFile = null;
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int sceneFrame = mapOutputFrameToSceneFrame(
                        outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                final int fileNumber = bounds.startFrame() + outputIndex;
                final Path frameFile = outputDir.resolve(String.format(Locale.ROOT, format, baseName, fileNumber));
                if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                    Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, sceneFrame);
                    renderAndWriteFramePngWithQuality(
                            renderCtx, frameTime, imageUnpremultiply, frameFile, options.quality());
                    lastSceneFrame = sceneFrame;
                    lastFrameFile = frameFile;
                }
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
        } catch (IOException | RuntimeException failure) {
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
        if (!sceneContext.hasSceneDocumentAliases()
                || !hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
                        MOVIE_INFO_DURATION,
                        MEDIA_APP_CTRL_INSTANCE,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_CANVAS_CREATE,
                        MEDIA_ARRAY_LIST_CREATE,
                        MEDIA_PROGRESS_MONITOR_DEFAULT,
                        MEDIA_EXPORT_GIF)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null
                || bounds.width() <= 0
                || bounds.height() <= 0
                || bounds.startFrame() < 0
                || bounds.endFrame() < bounds.startFrame()) {
            return invalidState(command);
        }
        final Path outputPath = command.file().toAbsolutePath().normalize();
        final Path outputFileName = outputPath.getFileName();
        if (outputFileName == null || !outputFileName.toString().endsWith(".gif") || Files.isDirectory(outputPath)) {
            return failed(command);
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null || !Files.isDirectory(parentDir) || !Files.isWritable(parentDir)) {
            return failed(command);
        }
        final Object appCtrlImpl = resolver.readStaticField(MEDIA_APP_CTRL_INSTANCE);
        if (appCtrlImpl == null) return unavailable(command);
        try {
            final Object progressMonitor = resolver.invokeStatic(MEDIA_PROGRESS_MONITOR_DEFAULT);
            if (progressMonitor == null) {
                return failed(command);
            }
            final Object canvas = resolver.construct(MEDIA_CANVAS_CREATE, bounds.width(), bounds.height());
            final Object list1 = resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final Object list2 = resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
            final Object[] gifArgs = new Object[gifContract.parameterCount()];
            gifArgs[gifContract.appCtrlArgIndex()] = appCtrlImpl;
            gifArgs[gifContract.sceneDocArgIndex()] = sceneDoc;
            gifArgs[gifContract.startFrameArgIndex()] = bounds.startFrame();
            gifArgs[gifContract.endFrameArgIndex()] = bounds.endFrame();
            gifArgs[gifContract.canvasArgIndex()] = canvas;
            gifArgs[gifContract.widthArgIndex()] = bounds.width();
            gifArgs[gifContract.heightArgIndex()] = bounds.height();
            gifArgs[gifContract.roundedFpsArgIndex()] = (int) Math.max(1L, Math.round(bounds.outputFps()));
            gifArgs[gifContract.outputFileArgIndex()] = outputPath.toFile();
            gifArgs[gifContract.loopCountArgIndex()] = options.loop() ? 0 : 1;
            gifArgs[gifContract.qualityArgIndex()] = options.quality();
            for (final int falseFlagIndex : gifContract.falseFlagArgIndices()) {
                gifArgs[falseFlagIndex] = Boolean.FALSE;
            }
            gifArgs[gifContract.transparentBackgroundArgIndex()] = options.transparentBackground();
            gifArgs[gifContract.fpsArgIndex()] = bounds.outputFps();
            gifArgs[gifContract.progressMonitorArgIndex()] = progressMonitor;
            gifArgs[gifContract.firstListArgIndex()] = list1;
            gifArgs[gifContract.secondListArgIndex()] = list2;
            final Object rawResult = resolver.invokeStatic(MEDIA_EXPORT_GIF, gifArgs);
            return Boolean.TRUE.equals(rawResult) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;
    private static final double MIN_AUDIO_VOLUME_DB = -96.0;
    private static final double MAX_AUDIO_VOLUME_DB = 24.0;
    private static final double VOLUME_CONSTANT_EPSILON_DB = 1e-4;
    private static final double VOLUME_ENVELOPE_EPSILON_DB = 1e-3;
    private static final double FPS_EQUALITY_EPSILON = 1e-9;
    static final int FILTER_COMPLEX_SCRIPT_THRESHOLD = 4096;
    private static final int ALOOP_MAX_SIZE_SAMPLES = Integer.MAX_VALUE;
    private static final String PNG_FORMAT_NAME = "png";
    private static final int PNG_QUALITY_MIN = 1;
    private static final int PNG_QUALITY_MAX = 100;
    private static final float IMAGEIO_MIN_COMPRESSION_QUALITY = 0.0f;
    private static final float IMAGEIO_MAX_COMPRESSION_QUALITY = 1.0f;
    private static final String FILTER_COMPLEX_SCRIPT_FILE_NAME = "filter_complex.txt";
    private static final String DECIMAL_3_FORMAT = "%.3f";
    private static final String DECIMAL_6_FORMAT = "%.6f";
    private static final String VOLUME_DB_FORMAT = "%.3fdB";
    private static final int DB_AMPLITUDE_DIVISOR = 20;
    private static final String UNITY_LINEAR_GAIN_EXPRESSION = "1.0";
    private static final double MILLIS_PER_SECOND = 1000.0;

    /** Breakpoint on a track's piecewise-linear volume envelope relative to the trimmed audio start. */
    record VolumeEnvelopePoint(double timeSec, double volumeDb) {}

    /** Immutable snapshot of an active unmuted sound track captured on the Cubism UI thread. */
    record VideoAudioTrackSnapshot(
            Path sourceFile,
            int startFrame,
            int internalOffsetFrames,
            int durationFrames,
            boolean repeat,
            double volumeDb,
            List<VolumeEnvelopePoint> volumeEnvelope) {
        VideoAudioTrackSnapshot {
            volumeEnvelope = volumeEnvelope == null ? List.of() : List.copyOf(volumeEnvelope);
        }

        VideoAudioTrackSnapshot(
                final Path sourceFile,
                final int startFrame,
                final int internalOffsetFrames,
                final int durationFrames,
                final boolean repeat,
                final double volumeDb) {
            this(sourceFile, startFrame, internalOffsetFrames, durationFrames, repeat, volumeDb, List.of());
        }
    }

    record VideoRenderStaging(
            EditorCommandResult immediateResult,
            Path tempDir,
            double sceneFps,
            double outputFps,
            int startFrame,
            int sceneTotalFrames,
            EditorVideoExportOptions options,
            List<VideoAudioTrackSnapshot> audioTracks) {
        VideoRenderStaging {
            audioTracks = audioTracks == null ? List.of() : List.copyOf(audioTracks);
        }

        static VideoRenderStaging immediate(final EditorCommandResult result) {
            return new VideoRenderStaging(result, null, 0.0, 0.0, 0, 0, null, List.of());
        }
    }

    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        final VideoRenderStaging staging = renderVideoFramesOnEdt(command);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return encodeRenderedVideoOffEdt(command, staging);
    }

    /** Renders scene PNG frames and captures active audio snapshots on the Cubism UI thread before encoding. */
    VideoRenderStaging renderVideoFramesOnEdt(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return VideoRenderStaging.immediate(rejected(command));
        final EditorVideoExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorVideoExportOptions typed)) {
                return VideoRenderStaging.immediate(rejected(command));
            }
            options = typed;
        } else {
            options = EditorVideoExportOptions.defaults();
        }
        if (!sceneContext.hasSceneDocumentAliases()
                || !hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
                        MOVIE_INFO_DURATION,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_FRAME_TIME_CREATE,
                        MEDIA_FRAME_TIME_SET,
                        MEDIA_RENDER_CTX_CREATE,
                        MEDIA_RENDER_CTX_DISPOSE,
                        MEDIA_RENDER_CTX_RENDER_FRAME,
                        MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE,
                        MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE,
                        MEDIA_IMAGE_UNPREMULTIPLY_APPLY,
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return VideoRenderStaging.immediate(unavailable(command));
        if (options.includeAudio() && !hasAllAudioExportAliases()) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return VideoRenderStaging.immediate(invalidState(command));
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return VideoRenderStaging.immediate(invalidState(command));
        final Object imageUnpremultiply = resolver.readStaticField(MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE);
        if (imageUnpremultiply == null) return VideoRenderStaging.immediate(unavailable(command));
        final List<VideoAudioTrackSnapshot> audioTracks;
        if (options.includeAudio()) {
            try {
                audioTracks = collectActiveAudioTracksOnEdt(sceneDoc, bounds);
            } catch (RuntimeException failure) {
                return VideoRenderStaging.immediate(failed(command));
            }
            if (audioTracks == null) {
                return VideoRenderStaging.immediate(failed(command));
            }
        } else {
            audioTracks = List.of();
        }
        Path tempDir = null;
        Object renderCtx = null;
        boolean staged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            renderCtx = createRenderContext(
                    sceneDoc,
                    bounds.width(),
                    bounds.height(),
                    options.transparentBackground(),
                    mediaProfile.renderContext());
            if (renderCtx == null) return VideoRenderStaging.immediate(failed(command));
            final Object frameTime = resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            final int outputFrameCount =
                    computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            int lastSceneFrame = Integer.MIN_VALUE;
            Path lastFrameFile = null;
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int sceneFrame = mapOutputFrameToSceneFrame(
                        outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                final Path frameFile = tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", outputIndex));
                if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                    Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, sceneFrame);
                    renderAndWriteFramePng(renderCtx, frameTime, imageUnpremultiply, frameFile);
                    lastSceneFrame = sceneFrame;
                    lastFrameFile = frameFile;
                }
            }
            staged = true;
            return new VideoRenderStaging(
                    null,
                    tempDir,
                    bounds.sceneFps(),
                    bounds.outputFps(),
                    bounds.startFrame(),
                    bounds.sceneTotalFrames(),
                    options,
                    audioTracks);
        } catch (IOException | RuntimeException failure) {
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            if (renderCtx != null) {
                resolver.invoke(MEDIA_RENDER_CTX_DISPOSE, renderCtx);
            }
            if (!staged && tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    private boolean hasAllAudioExportAliases() {
        return hasAll(
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_SOUND_TRACKS,
                MEDIA_SOUND_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME,
                MEDIA_SOUND_TRACK_DEFAULT_VOLUME,
                MEDIA_SOUND_TRACK_START_FRAME,
                MEDIA_TRACK_IS_SOUND_TRACK,
                MEDIA_TRACK_MUTE,
                MEDIA_TRACK_VISIBLE_IN_HIERARCHY,
                MEDIA_TRACK_SOLO_OR_VISIBLE,
                MEDIA_TRACK_START,
                MEDIA_TRACK_INTERNAL_OFFSET,
                MEDIA_TRACK_DURATION,
                MEDIA_TRACK_IS_REPEAT,
                MEDIA_TRACK_SOUND_EFFECT,
                MEDIA_LINKED_TRACK_RESOURCE_REF,
                MEDIA_RESOURCE_REF_SRC_FILE,
                MEDIA_SOUND_EFFECT_ATTR_VOLUME,
                MEDIA_ATTR_VOLUME_DOUBLE_VALUE,
                MEDIA_ATTR_VOLUME_KEY_FRAMES);
    }

    /**
     * Collects active, unmuted, hierarchy-visible top-level and nested sound tracks overlapping
     * {@code [bounds.startFrame(), bounds.endFrame()]}.
     * Returns {@code null} to fail closed when an active overlapping sound track references a missing or unreadable file.
     */
    private List<VideoAudioTrackSnapshot> collectActiveAudioTracksOnEdt(
            final Object sceneDoc, final SceneExportBounds bounds) {
        final Object animation = sceneContext.animation(sceneDoc);
        if (animation == null) return List.of();
        final Object scene = resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return List.of();
        final Object rawEntries = resolver.invoke(SCENE_ALL_SOUND_TRACKS, scene);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final List<VideoAudioTrackSnapshot> snapshots = new ArrayList<>();
        for (Object entry : entries) {
            if (entry == null) continue;
            final Object track = resolver.invoke(MEDIA_SOUND_TRACK_ENTRY_TRACK, entry);
            if (track == null || !resolver.isInstance(MEDIA_SOUND_TRACK, track)) continue;
            if (!Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_IS_SOUND_TRACK, track))) continue;
            if (Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_MUTE, track))) continue;
            final boolean visibleInHierarchy =
                    Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_VISIBLE_IN_HIERARCHY, track));
            final boolean soloOrVisible = Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_SOLO_OR_VISIBLE, track));
            if (!visibleInHierarchy || !soloOrVisible) continue;

            final Object parentSceneTrack = resolver.invoke(MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK, entry);
            if (parentSceneTrack != null) {
                if (Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_MUTE, parentSceneTrack))) continue;
                final boolean parentVisible =
                        Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_VISIBLE_IN_HIERARCHY, parentSceneTrack));
                final boolean parentSoloOrVisible =
                        Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_SOLO_OR_VISIBLE, parentSceneTrack));
                if (!parentVisible || !parentSoloOrVisible) continue;
            }

            final int durationFrames = asInt(resolver.invoke(MEDIA_TRACK_DURATION, track), 0);
            if (durationFrames <= 0) continue;

            final int trackStartFrame = asInt(resolver.invoke(MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME, entry), 0);
            final int rawLocalStart = asInt(resolver.invoke(MEDIA_TRACK_START, track), 0);
            final int trackLocalStart = rawLocalStart != 0
                    ? rawLocalStart
                    : asInt(resolver.invoke(MEDIA_SOUND_TRACK_START_FRAME, track), 0);
            final int nestedFrameShift = trackStartFrame - trackLocalStart;
            final int internalOffsetFrames = Math.max(0, asInt(resolver.invoke(MEDIA_TRACK_INTERNAL_OFFSET, track), 0));
            final boolean repeat = Boolean.TRUE.equals(resolver.invoke(MEDIA_TRACK_IS_REPEAT, track));

            if (trackStartFrame > bounds.endFrame()) continue;
            if (!repeat && (long) trackStartFrame + durationFrames <= bounds.startFrame()) continue;

            final Object resourceRef = resolver.invoke(MEDIA_LINKED_TRACK_RESOURCE_REF, track);
            final Object rawFile =
                    resourceRef == null ? null : resolver.invoke(MEDIA_RESOURCE_REF_SRC_FILE, resourceRef);
            if (!(rawFile instanceof File srcFile)) {
                return null;
            }
            final Path normalizedFile = srcFile.toPath().toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalizedFile) || !Files.isReadable(normalizedFile)) {
                return null;
            }

            final int activeStartFrame = Math.max(bounds.startFrame(), trackStartFrame);
            final int activeEndFrame = repeat
                    ? bounds.endFrame()
                    : (int) Math.min(bounds.endFrame(), (long) trackStartFrame + durationFrames - 1L);
            final TrackVolumeResolution volume =
                    resolveTrackVolume(track, activeStartFrame, activeEndFrame, nestedFrameShift, bounds.sceneFps());
            snapshots.add(new VideoAudioTrackSnapshot(
                    normalizedFile,
                    trackStartFrame,
                    internalOffsetFrames,
                    durationFrames,
                    repeat,
                    volume.constantDb(),
                    volume.envelope()));
        }
        return List.copyOf(snapshots);
    }

    private record TrackVolumeResolution(double constantDb, List<VolumeEnvelopePoint> envelope) {}

    private TrackVolumeResolution resolveTrackVolume(
            final Object track,
            final int activeStartFrame,
            final int activeEndFrame,
            final int nestedFrameShift,
            final double sceneFps) {
        double defaultVolumeDb = 0.0;
        final Object rawDefault = resolver.invoke(MEDIA_SOUND_TRACK_DEFAULT_VOLUME, track);
        if (rawDefault instanceof Number num && Double.isFinite(num.doubleValue())) {
            defaultVolumeDb = num.doubleValue();
        }
        final Object soundEffect = resolver.invoke(MEDIA_TRACK_SOUND_EFFECT, track);
        if (soundEffect != null) {
            try {
                final Object attrVolume = resolver.invoke(MEDIA_SOUND_EFFECT_ATTR_VOLUME, soundEffect);
                if (attrVolume != null) {
                    final Object rawKeyFrames = resolver.invoke(MEDIA_ATTR_VOLUME_KEY_FRAMES, attrVolume);
                    if (rawKeyFrames instanceof int[] keyFrames
                            && keyFrames.length > 1
                            && activeEndFrame > activeStartFrame) {
                        final int sampleCount = activeEndFrame - activeStartFrame + 1;
                        final double[] samples = new double[sampleCount];
                        double minDb = Double.POSITIVE_INFINITY;
                        double maxDb = Double.NEGATIVE_INFINITY;
                        for (int offset = 0; offset < sampleCount; offset++) {
                            final int evalFrame = (activeStartFrame + offset) - nestedFrameShift;
                            final double value = evaluateAttrVolumeDb(defaultVolumeDb, attrVolume, evalFrame);
                            samples[offset] = value;
                            if (value < minDb) minDb = value;
                            if (value > maxDb) maxDb = value;
                        }
                        if (maxDb - minDb > VOLUME_CONSTANT_EPSILON_DB) {
                            return new TrackVolumeResolution(samples[0], compressCollinearEnvelope(samples, sceneFps));
                        }
                        return new TrackVolumeResolution(samples[0], List.of());
                    }
                    final double constantDb =
                            evaluateAttrVolumeDb(defaultVolumeDb, attrVolume, activeStartFrame - nestedFrameShift);
                    return new TrackVolumeResolution(constantDb, List.of());
                }
            } catch (RuntimeException ignored) {
                // Fall back to default volume when the sound effect volume attribute is uninitialized.
            }
        }
        return new TrackVolumeResolution(clampVolumeDb(defaultVolumeDb), List.of());
    }

    private double evaluateAttrVolumeDb(final double defaultVolumeDb, final Object attrVolume, final int evalFrame) {
        double volumeDb = defaultVolumeDb;
        final Object rawAttrValue = resolver.invoke(MEDIA_ATTR_VOLUME_DOUBLE_VALUE, attrVolume, evalFrame);
        if (rawAttrValue instanceof Number num && Double.isFinite(num.doubleValue())) {
            volumeDb += num.doubleValue();
        }
        return clampVolumeDb(volumeDb);
    }

    private static double clampVolumeDb(final double volumeDb) {
        return Math.max(MIN_AUDIO_VOLUME_DB, Math.min(MAX_AUDIO_VOLUME_DB, volumeDb));
    }

    static List<VolumeEnvelopePoint> compressCollinearEnvelope(final double[] samples, final double sceneFps) {
        if (samples.length == 0) {
            return List.of();
        }
        if (samples.length == 1) {
            return List.of(new VolumeEnvelopePoint(0.0, samples[0]));
        }
        final List<Integer> keptIndices = new ArrayList<>();
        keptIndices.add(0);
        int anchorIndex = 0;
        for (int i = 1; i < samples.length - 1; i++) {
            final double y0 = samples[anchorIndex];
            final double yNext = samples[i + 1];
            final double expected = y0 + (yNext - y0) * ((double) (i - anchorIndex) / (double) ((i + 1) - anchorIndex));
            if (Math.abs(samples[i] - expected) > VOLUME_ENVELOPE_EPSILON_DB) {
                keptIndices.add(i);
                anchorIndex = i;
            }
        }
        keptIndices.add(samples.length - 1);
        final List<VolumeEnvelopePoint> points = new ArrayList<>(keptIndices.size());
        for (final int index : keptIndices) {
            points.add(new VolumeEnvelopePoint(index / sceneFps, samples[index]));
        }
        return List.copyOf(points);
    }

    private static int asInt(final Object raw, final int fallback) {
        return raw instanceof Number num ? num.intValue() : fallback;
    }

    /** Encodes staged PNG frames and audio snapshots through ffmpeg off the UI thread with a bounded timeout. */
    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        final Path tempDir = staging.tempDir();
        try {
            final List<String> ffmpegCmd = buildVideoEncodeCommand(
                    tempDir,
                    command.file(),
                    staging.outputFps(),
                    staging.sceneFps(),
                    staging.startFrame(),
                    staging.sceneTotalFrames(),
                    staging.options(),
                    staging.audioTracks());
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
        for (final File soundFile : soundFiles) {
            if (soundFile == null) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
        }
        if (!sceneContext.hasSceneAnimationAliases()
                || !hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_GET_RESOURCE_FOR,
                        RESOURCE_MANAGER_ROOT_GROUP,
                        RESOURCE_LINKED_SOUND,
                        RESOURCE_LINKED_SOUND_CREATE,
                        RESOURCE_GROUP_ADD,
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
        final Object animation = sceneContext.activeAnimation();
        if (animation == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object resourceManager = resolver.invoke(ANIMATION_RESOURCE_MANAGER, animation);
        if (resourceManager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object rootGroup = resolver.invoke(RESOURCE_MANAGER_ROOT_GROUP, resourceManager);
        if (rootGroup == null) {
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
            final List<Object> soundResources = new ArrayList<>(soundFiles.size());
            for (final File soundFile : soundFiles) {
                final Object existing = resolver.invoke(RESOURCE_MANAGER_GET_RESOURCE_FOR, resourceManager, soundFile);
                final Object soundResource;
                if (existing != null && resolver.isInstance(RESOURCE_LINKED_SOUND, existing)) {
                    soundResource = existing;
                } else {
                    soundResource = resolver.construct(RESOURCE_LINKED_SOUND_CREATE, soundFile);
                    if (soundResource == null) {
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
                    }
                    resolver.invoke(RESOURCE_GROUP_ADD, rootGroup, soundResource, -1);
                }
                soundResources.add(soundResource);
            }
            resolver.invokeStatic(
                    CREATE_SCENE_FROM_SOUNDS_EXECUTE, timelineHelper, app, linkedModel, List.copyOf(soundResources));
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    private Object createRenderContext(
            final Object sceneDoc,
            final int width,
            final int height,
            final boolean transparent,
            final MediaExportContractCatalog.RenderContextContract renderContextContract) {
        if (renderContextContract.hasExtraBooleanArg()) {
            return resolver.construct(
                    MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE, Boolean.FALSE);
        }
        return resolver.construct(MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE);
    }

    private void renderAndWriteFramePng(
            final Object renderCtx, final Object frameTime, final Object imageUnpremultiply, final Path frameFile) {
        final Object writableImage = resolver.invoke(MEDIA_RENDER_CTX_RENDER_FRAME, renderCtx, frameTime);
        if (writableImage == null) {
            throw new IllegalStateException("Rendered frame image is null");
        }
        final Object bufferedImage = resolver.invoke(MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE, writableImage);
        if (bufferedImage == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is null");
        }
        resolver.invoke(MEDIA_IMAGE_UNPREMULTIPLY_APPLY, imageUnpremultiply, bufferedImage);
        resolver.invoke(MEDIA_WRITABLE_IMAGE_WRITE_IMAGE, writableImage, frameFile.toFile());
    }

    private void renderAndWriteFramePngWithQuality(
            final Object renderCtx,
            final Object frameTime,
            final Object imageUnpremultiply,
            final Path frameFile,
            final int quality) {
        final Object writableImage = resolver.invoke(MEDIA_RENDER_CTX_RENDER_FRAME, renderCtx, frameTime);
        if (writableImage == null) {
            throw new IllegalStateException("Rendered frame image is null");
        }
        final Object bufferedImage = resolver.invoke(MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE, writableImage);
        if (bufferedImage == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is null");
        }
        resolver.invoke(MEDIA_IMAGE_UNPREMULTIPLY_APPLY, imageUnpremultiply, bufferedImage);
        if (bufferedImage instanceof BufferedImage image) {
            writePngWithQuality(image, frameFile, quality);
        } else {
            resolver.invoke(MEDIA_WRITABLE_IMAGE_WRITE_IMAGE, writableImage, frameFile.toFile());
        }
    }

    /**
     * Writes an ARGB {@link BufferedImage} as lossless PNG using {@code quality} in {@code [1, 100]}
     * where {@code 100} (the default) requests maximum deflate compression (smallest output file,
     * JDK {@code PNGImageWriter} {@code compressionQuality = 0.0f}) and {@code 1} requests minimum
     * deflate compression (fastest encode, {@code compressionQuality = 1.0f}).
     */
    static void writePngWithQuality(final BufferedImage image, final Path frameFile, final int quality) {
        final Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(PNG_FORMAT_NAME);
        if (!writers.hasNext()) {
            throw new IllegalStateException("No PNG ImageWriter available");
        }
        final ImageWriter writer = writers.next();
        try {
            final ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                final float compressionQuality = Math.max(
                        IMAGEIO_MIN_COMPRESSION_QUALITY,
                        Math.min(
                                IMAGEIO_MAX_COMPRESSION_QUALITY,
                                (PNG_QUALITY_MAX - quality) / (float) (PNG_QUALITY_MAX - PNG_QUALITY_MIN)));
                param.setCompressionQuality(compressionQuality);
            }
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(frameFile.toFile())) {
                if (ios == null) {
                    throw new IOException("Could not open PNG output stream for " + frameFile);
                }
                writer.setOutput(ios);
                writer.write(null, new IIOImage(image, null, null), param);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } finally {
            writer.dispose();
        }
    }

    private static boolean isSameFps(final double sceneFps, final double outputFps) {
        return Math.abs(outputFps - sceneFps) < FPS_EQUALITY_EPSILON;
    }

    static int computeOutputFrameCount(final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        final int clampedSceneFrames = Math.max(1, sceneTotalFrames);
        if (isSameFps(sceneFps, outputFps)) {
            return clampedSceneFrames;
        }
        final double durationSec = clampedSceneFrames / sceneFps;
        return Math.max(1, (int) Math.ceil(durationSec * outputFps - FPS_EQUALITY_EPSILON));
    }

    static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        if (isSameFps(sceneFps, outputFps)) {
            return Math.min(endFrame, startFrame + Math.max(0, outputIndex));
        }
        final double timestampSec = Math.max(0, outputIndex) / outputFps;
        final int offset = Math.max(0, (int) Math.floor(timestampSec * sceneFps + FPS_EQUALITY_EPSILON));
        return Math.min(endFrame, startFrame + offset);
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
        final double outputFps = requestedFps > 0.0 ? requestedFps : sceneFps;
        final int startFrame = Math.max(0, requestedStartFrame);
        final int endFrame = requestedEndFrame > 0 ? requestedEndFrame : Math.max(startFrame, duration - 1);
        if (startFrame > endFrame) {
            return null;
        }
        return new SceneExportBounds(width, height, sceneFps, outputFps, startFrame, endFrame);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double fps,
            final int startFrame,
            final int totalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        return buildVideoEncodeCommand(tempDir, outputFile, fps, fps, startFrame, totalFrames, options, audioTracks);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double outputFps,
            final double sceneFps,
            final int startFrame,
            final int sceneTotalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        final List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-framerate");
        cmd.add(String.format(Locale.ROOT, DECIMAL_3_FORMAT, outputFps));
        cmd.add("-i");
        cmd.add(tempDir.resolve("frame_%06d.png").toString());

        final boolean hasAudio = audioTracks != null && !audioTracks.isEmpty();
        if (hasAudio) {
            for (VideoAudioTrackSnapshot track : audioTracks) {
                cmd.add("-i");
                cmd.add(track.sourceFile().toAbsolutePath().normalize().toString());
            }
            final int outputFrameCount = computeOutputFrameCount(sceneTotalFrames, sceneFps, outputFps);
            final double outputDurationSec = outputFrameCount / outputFps;
            final String filterGraph =
                    buildAudioFilterComplex(audioTracks, sceneFps, startFrame, sceneTotalFrames, outputDurationSec);
            if (filterGraph.length() > FILTER_COMPLEX_SCRIPT_THRESHOLD) {
                final Path scriptFile = tempDir.resolve(FILTER_COMPLEX_SCRIPT_FILE_NAME);
                try {
                    Files.createDirectories(tempDir);
                    Files.writeString(scriptFile, filterGraph, StandardCharsets.UTF_8);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
                cmd.add("-filter_complex_script");
                cmd.add(scriptFile.toString());
            } else {
                cmd.add("-filter_complex");
                cmd.add(filterGraph);
            }
            cmd.add("-map");
            cmd.add("0:v");
            cmd.add("-map");
            cmd.add("[aout]");
        }

        final int crf = Math.max(0, Math.min(51, 51 - (options.quality() * 51) / 100));
        switch (options.format()) {
            case MP4 -> {
                cmd.add("-c:v");
                cmd.add("libx264");
                cmd.add("-pix_fmt");
                cmd.add("yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
            case MOV -> {
                cmd.add("-c:v");
                cmd.add(options.transparentBackground() ? "qtrle" : "prores_ks");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "argb" : "yuva444p10le");
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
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
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("libopus");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
        }
        cmd.add(outputFile.toString());
        return cmd;
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames) {
        return buildAudioFilterComplex(audioTracks, fps, exportStartFrame, totalFrames, Math.max(1, totalFrames) / fps);
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames,
            final double outputDurationSec) {
        final String totalDurationFormatted = formatSeconds(outputDurationSec);
        final StringBuilder graph = new StringBuilder();
        for (int i = 0; i < audioTracks.size(); i++) {
            final VideoAudioTrackSnapshot track = audioTracks.get(i);
            final int inputIdx = i + 1;
            final int offsetFrames = Math.max(0, track.internalOffsetFrames());
            final int clipFrames = Math.max(1, track.durationFrames());
            final int relStartFrames = track.startFrame() - exportStartFrame;
            final long delayMs = relStartFrames > 0 ? Math.round((relStartFrames / fps) * MILLIS_PER_SECOND) : 0L;

            graph.append('[').append(inputIdx).append(":a]");
            if (track.repeat()) {
                final double offsetSec = offsetFrames / fps;
                final double clipSec = clipFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(offsetSec))
                        .append(":duration=")
                        .append(formatSeconds(clipSec))
                        .append(",asetpts=PTS-STARTPTS,aloop=loop=-1:size=")
                        .append(ALOOP_MAX_SIZE_SAMPLES);
                if (relStartFrames >= 0) {
                    final double playSec = Math.max(1, totalFrames - relStartFrames) / fps;
                    graph.append(",atrim=duration=")
                            .append(formatSeconds(playSec))
                            .append(",asetpts=PTS-STARTPTS");
                } else {
                    final int preRollFrames = Math.floorMod(-relStartFrames, clipFrames);
                    final double preRollSec = preRollFrames / fps;
                    graph.append(",atrim=start=")
                            .append(formatSeconds(preRollSec))
                            .append(":duration=")
                            .append(totalDurationFormatted)
                            .append(",asetpts=PTS-STARTPTS");
                }
            } else {
                final int preRollFrames = Math.max(0, -relStartFrames);
                final int remainingClipFrames = Math.max(1, clipFrames - preRollFrames);
                final int remainingWindowFrames = Math.max(1, totalFrames - Math.max(0, relStartFrames));
                final int playFrames = Math.min(remainingClipFrames, remainingWindowFrames);
                final double trimStartSec = (offsetFrames + preRollFrames) / fps;
                final double trimDurationSec = playFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(trimStartSec))
                        .append(":duration=")
                        .append(formatSeconds(trimDurationSec))
                        .append(",asetpts=PTS-STARTPTS");
            }
            if (track.volumeEnvelope().size() >= 2) {
                graph.append(",volume=eval=frame:volume='")
                        .append(buildPiecewiseVolumeExpression(track.volumeEnvelope()))
                        .append('\'');
            } else {
                graph.append(",volume=").append(String.format(Locale.ROOT, VOLUME_DB_FORMAT, track.volumeDb()));
            }
            if (delayMs > 0L) {
                graph.append(",adelay=").append(delayMs).append(":all=1");
            }
            graph.append("[a").append(i).append("];");
        }
        if (audioTracks.size() == 1) {
            graph.append("[a0]apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        } else {
            for (int i = 0; i < audioTracks.size(); i++) {
                graph.append("[a").append(i).append(']');
            }
            graph.append("amix=inputs=")
                    .append(audioTracks.size())
                    .append(":duration=longest:dropout_transition=0:normalize=0,apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        }
        return graph.toString();
    }

    static String buildPiecewiseVolumeExpression(final List<VolumeEnvelopePoint> points) {
        if (points.isEmpty()) {
            return UNITY_LINEAR_GAIN_EXPRESSION;
        }
        if (points.size() == 1) {
            return "pow(10,("
                    + String.format(Locale.ROOT, DECIMAL_3_FORMAT, points.get(0).volumeDb()) + ")/"
                    + DB_AMPLITUDE_DIVISOR + ")";
        }
        final StringBuilder dbExpr = new StringBuilder();
        final int segmentCount = points.size() - 1;
        for (int i = 0; i < segmentCount; i++) {
            final VolumeEnvelopePoint p0 = points.get(i);
            final VolumeEnvelopePoint p1 = points.get(i + 1);
            dbExpr.append("if(lt(t,").append(formatSeconds(p1.timeSec())).append("),");
            final double dt = p1.timeSec() - p0.timeSec();
            final double dDb = p1.volumeDb() - p0.volumeDb();
            if (dt <= 0.0 || Math.abs(dDb) <= VOLUME_CONSTANT_EPSILON_DB) {
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
            } else {
                final double slope = dDb / dt;
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
                if (slope >= 0.0) {
                    dbExpr.append('+').append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                } else {
                    dbExpr.append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                }
                dbExpr.append("*(t-").append(formatSeconds(p0.timeSec())).append(')');
            }
            dbExpr.append(',');
        }
        dbExpr.append(String.format(
                Locale.ROOT, DECIMAL_3_FORMAT, points.get(points.size() - 1).volumeDb()));
        for (int i = 0; i < segmentCount; i++) {
            dbExpr.append(')');
        }
        return "pow(10,(" + dbExpr + ")/" + DB_AMPLITUDE_DIVISOR + ")";
    }

    private static String formatSeconds(final double seconds) {
        return String.format(Locale.ROOT, DECIMAL_6_FORMAT, Math.max(0.0, seconds));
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

    private record SceneExportBounds(
            int width, int height, double sceneFps, double outputFps, int startFrame, int endFrame) {
        int sceneTotalFrames() {
            return endFrame - startFrame + 1;
        }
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
        return sceneContext.activeSceneDocument();
    }

    private Object resolveMotionExportableTrack(final EditorModelTrackTarget target) {
        return resolveTrackByClass(TRACK_MOTION_EXPORTABLE, target);
    }

    private Object resolveLive2DModelTrack(final EditorModelTrackTarget target) {
        return resolveTrackByClass(TRACK_LIVE2D_MODEL, target);
    }

    private Object resolveTrackByClass(final String trackClassAlias, final EditorModelTrackTarget target) {
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return null;
        final Object animation = sceneContext.animation(sceneDoc);
        if (animation == null) return null;
        final Object scene = resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return null;
        final Object rawTracks = resolver.invoke(SCENE_ALL_TRACKS, scene);
        if (!(rawTracks instanceof List<?> tracks)) return null;
        final List<Object> modelTracks = new ArrayList<>();
        for (Object track : tracks) {
            if (track != null && resolver.isInstance(trackClassAlias, track)) {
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

    static byte[][] encodeTexturesPng(final List<CubismExportTexture> textures) throws IOException {
        return encodeTexturesPng(textures, CubismExportTexture::encodePng);
    }

    static byte[][] encodeTexturesPng(final List<CubismExportTexture> textures, final TexturePngEncoder encoder)
            throws IOException {
        Objects.requireNonNull(textures, "textures");
        Objects.requireNonNull(encoder, "encoder");
        final int pageCount = textures.size();
        final byte[][] encoded = new byte[pageCount][];
        if (pageCount == 0) {
            return encoded;
        }
        if (pageCount == 1 || TEXTURE_ENCODE_WORKER_COUNT == 1) {
            for (int i = 0; i < pageCount; i++) {
                encoded[i] = encoder.encode(textures.get(i), true);
            }
            return encoded;
        }

        // Disable nested strip fan-out when multiple pages already run concurrently on the shared lane.
        final List<CompletableFuture<byte[]>> futures = new ArrayList<>(pageCount);
        final AtomicReferenceArray<Future<?>> submittedTasks = new AtomicReferenceArray<>(pageCount);
        final AtomicBoolean batchFailed = new AtomicBoolean(false);
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        for (int i = 0; i < pageCount; i++) {
            futures.add(new CompletableFuture<>());
        }

        for (int i = 0; i < pageCount; i++) {
            if (Thread.currentThread().isInterrupted()) {
                batchFailed.set(true);
                cancelTextureEncodeBatch(futures, submittedTasks);
                throw new InterruptedIOException("PNG texture encoding interrupted");
            }
            if (batchFailed.get()) {
                futures.get(i).cancel(true);
                continue;
            }
            final CubismExportTexture texture = textures.get(i);
            final CompletableFuture<byte[]> completion = futures.get(i);
            final Runnable task = () -> {
                if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                    completion.cancel(true);
                    Thread.interrupted();
                    return;
                }
                try {
                    completion.complete(encoder.encode(texture, false));
                } catch (final Throwable failure) {
                    // @containment-exempt: cancel sibling tasks and unblock awaiting future before rethrowing fatal
                    if (firstFailure.compareAndSet(null, failure)) {
                        batchFailed.set(true);
                        cancelTextureEncodeBatch(futures, submittedTasks);
                    }
                    completion.completeExceptionally(failure);
                    FatalErrors.rethrowIfFatal(failure);
                } finally {
                    // Clear any batch-cancellation interrupt before returning this daemon thread to the shared pool.
                    Thread.interrupted();
                }
            };
            try {
                final Future<?> submitted = TEXTURE_ENCODE_LANE.submit(task);
                submittedTasks.set(i, submitted);
                if (batchFailed.get()) {
                    submitted.cancel(true);
                    cancelTextureEncodeBatch(futures, submittedTasks);
                }
            } catch (final RejectedExecutionException saturated) {
                try {
                    completion.complete(encoder.encode(texture, false));
                } catch (final Throwable failure) {
                    // @containment-exempt: cancel sibling tasks and complete batch future before rethrowing fatal
                    if (firstFailure.compareAndSet(null, failure)) {
                        batchFailed.set(true);
                        cancelTextureEncodeBatch(futures, submittedTasks);
                    }
                    completion.completeExceptionally(failure);
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
        }

        for (int i = 0; i < pageCount; i++) {
            try {
                encoded[i] = futures.get(i).get();
            } catch (InterruptedException interrupted) {
                batchFailed.set(true);
                cancelTextureEncodeBatch(futures, submittedTasks);
                Thread.currentThread().interrupt();
                final InterruptedIOException io = new InterruptedIOException("PNG texture encoding interrupted");
                io.initCause(interrupted);
                throw io;
            } catch (ExecutionException wrapped) {
                batchFailed.set(true);
                cancelTextureEncodeBatch(futures, submittedTasks);
                final Throwable root = firstFailure.get();
                throw unwrapTextureEncodeFailure(root != null ? root : wrapped.getCause());
            } catch (CancellationException cancelled) {
                batchFailed.set(true);
                cancelTextureEncodeBatch(futures, submittedTasks);
                final Throwable root = firstFailure.get();
                throw unwrapTextureEncodeFailure(root != null ? root : cancelled);
            }
        }
        return encoded;
    }

    private static void cancelTextureEncodeBatch(
            final List<CompletableFuture<byte[]>> futures, final AtomicReferenceArray<Future<?>> submittedTasks) {
        for (CompletableFuture<byte[]> future : futures) {
            future.cancel(true);
        }
        for (int i = 0; i < submittedTasks.length(); i++) {
            final Future<?> submitted = submittedTasks.get(i);
            if (submitted != null) {
                submitted.cancel(true);
            }
        }
    }

    private static IOException unwrapTextureEncodeFailure(final Throwable cause) {
        if (cause == null) {
            return new IOException("PNG texture encoding failed");
        }
        FatalErrors.rethrowIfFatal(cause);
        if (cause instanceof IOException io) {
            return io;
        }
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException("PNG texture encoding failed: " + cause.getMessage(), cause);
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
