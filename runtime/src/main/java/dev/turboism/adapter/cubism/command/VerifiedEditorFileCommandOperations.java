package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.batch.StagedVideoScene;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.core.io.TempFiles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.command.MtnMotionNormalizer;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 */
final class VerifiedEditorFileCommandOperations implements AutoCloseable {

    static final String TEXTURE_ENCODE_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-embedded-export-png";
    static final int MAX_TEXTURE_ENCODE_WORKERS = 8;
    static final int TEXTURE_ENCODE_QUEUE_CAPACITY = 256;
    static final int TEXTURE_ENCODE_WORKER_COUNT = Math.max(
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

    static final String CSV_INSTANCE = "cubism.editor-command.file.csv.instance";
    static final String CSV_OBJECT_HEADER = "cubism.editor-command.file.csv.object-header";
    static final String CSV_PARAM_HEADER = "cubism.editor-command.file.csv.param-header";
    static final String CSV_TYPE_HANDLERS = "cubism.editor-command.file.csv.type-handlers";
    static final String CSV_FILTER_CREATE_V50 = "cubism.editor-command.file.csv.filter-create-v50";
    static final String CSV_FILTER_CREATE_V53 = "cubism.editor-command.file.csv.filter-create-v53";
    static final String CSV_COLLECT_OBJECT_ROWS = "cubism.editor-command.file.csv.collect-object-rows";
    static final String CSV_PARSE_OBJECT_ROW = "cubism.editor-command.file.csv.parse-object-row";
    static final String CSV_PARSE_PARAM_ROW = "cubism.editor-command.file.csv.parse-param-row";
    static final String CSV_APPLY_PARAM_GROUP = "cubism.editor-command.file.csv.apply-param-group";
    static final String CSV_APPLY_PARAM = "cubism.editor-command.file.csv.apply-param";
    static final String CSV_REFRESH_DOCUMENT = "cubism.editor-command.file.csv.refresh-document";
    static final String CSV_OBJECT_ROW_GUID = "cubism.editor-command.file.csv.object-row.guid";
    static final String CSV_OBJECT_ROW_TYPE = "cubism.editor-command.file.csv.object-row.type";
    static final String CSV_OBJECT_ROW_ID = "cubism.editor-command.file.csv.object-row.id";
    static final String CSV_OBJECT_ROW_NAME = "cubism.editor-command.file.csv.object-row.name";
    static final String CSV_PARAM_ROW_GUID = "cubism.editor-command.file.csv.param-row.guid";
    static final String CSV_PARAM_ROW_TYPE = "cubism.editor-command.file.csv.param-row.type";
    static final String CSV_PARAM_ROW_ID = "cubism.editor-command.file.csv.param-row.id";
    static final String CSV_PARAM_ROW_NAME = "cubism.editor-command.file.csv.param-row.name";
    static final String CSV_PARAM_ROW_MIN = "cubism.editor-command.file.csv.param-row.min";
    static final String CSV_PARAM_ROW_DEFAULT = "cubism.editor-command.file.csv.param-row.default";
    static final String CSV_PARAM_ROW_MAX = "cubism.editor-command.file.csv.param-row.max";
    static final String CSV_HANDLER_APPLY = "cubism.editor-command.file.csv.handler.apply";
    static final String MODEL_ROOT_PART = "cubism.editor-command.file.model.root-part";
    static final String PART_CHILDREN = "cubism.editor-command.file.part.children";
    static final String MODEL_HANDLER = "cubism.editor-command.file.model.handler";
    static final String MODEL_HANDLER_ID_TABLE = "cubism.editor-command.file.model-handler.id-table";
    static final String ID_TABLE_ALL_IDS = "cubism.editor-command.file.id-table.all-ids";
    static final String ID_VALIDATOR_INSTANCE = "cubism.editor-command.file.id-validator.instance";
    static final String ID_VALIDATOR_IS_VALID = "cubism.editor-command.file.id-validator.is-valid";
    static final String OBJECT_GET_GUID = "cubism.editor-command.file.object.get-guid";
    static final String PARAM_SET_COMPANION = "cubism.editor-command.file.param-set.companion";
    static final String PARAM_SET_GROUPS = "cubism.editor-command.file.param-set.groups";
    static final String PARAM_SET_PARAMS = "cubism.editor-command.file.param-set.params";
    static final String PARAM_GROUP_GUID_COMPANION = "cubism.editor-command.file.param-group-guid.companion";
    static final String PARAM_GROUP_GUID_ROOT = "cubism.editor-command.file.param-group-guid.root";
    static final String PARAM_GROUP_GUID = "cubism.editor-command.file.param-group.guid";
    static final String PARAM_GROUP_ID = "cubism.editor-command.file.param-group.id";
    static final String PARAM_GROUP_NAME = "cubism.editor-command.file.param-group.name";
    static final String PARAM_GROUP_LABEL_COLOR = "cubism.editor-command.file.param-group.label-color";
    static final String PARAM_GROUP_VISIBILITY_COLOR = "cubism.editor-command.file.param-group.visibility-color";
    static final String LABEL_COLOR_TYPE = "cubism.editor-command.file.label-color.type";
    static final String PARAM_GUID = "cubism.editor-command.file.param.guid";
    static final String PARAM_PARENT_GROUP = "cubism.editor-command.file.param.parent-group";
    static final String MODELING_DOC_EDIT_MODE = "cubism.editor-command.file.modeling-doc.edit-mode";
    static final String MODELING_DOC_COMPLETE_PACK = "cubism.editor-command.file.modeling-doc.complete-pack";
    static final String COMPLETE_PACK_UPDATE_PARAMETER = "cubism.editor-command.file.complete-pack.update-parameter";
    static final String GROUP_UNDO_UNDO = "cubism.editor-command.file.group-undo.undo";
    static final String PARAM_GROUP_ID_STRING = "cubism.editor-command.file.param-group-id.id-string";
    static final String PARAM_ID_STRING = "cubism.editor-command.file.param-id.id-string";
    static final String CSV_NATIVE_UNDO_LABEL = "convert part id and parameter id";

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
    static final String SCENE_SOURCE_SCENE_NAME = "cubism.editor-command.file.scene-source.scene-name";
    static final String SCENE_SOURCE_GUID = "cubism.editor-command.file.scene-source.guid";
    static final String SCENE_SOURCE_TAG = "cubism.editor-command.file.scene-source.tag";
    static final String SCENE_SOURCE_SET_TAG = "cubism.editor-command.file.scene-source.set-tag";
    static final String FILE_GUID_VALUE = "cubism.editor-command.file.guid.value";
    static final String FILE_SCENE_DOC_EDIT_MODE = "cubism.editor-command.file.scene-doc.edit-mode";
    static final String FILE_SCENE_EDIT_MODE_IS_EDITING = "cubism.editor-command.file.scene-edit-mode.is-editing";
    static final String FILE_SCENE_EDIT_MODE_BEGIN_EDIT = "cubism.editor-command.file.scene-edit-mode.begin-edit";
    static final String FILE_SCENE_EDIT_MODE_END_EDIT = "cubism.editor-command.file.scene-edit-mode.end-edit";
    static final String FILE_GROUP_UNDO_ADD_EDIT = "cubism.editor-command.file.group-undo.add-edit";
    static final String FILE_UNDO_FACTORY_INSTANCE = "cubism.editor-command.file.undo-factory.instance";
    static final String FILE_UNDO_FACTORY_CREATE = "cubism.editor-command.file.undo-factory.create";
    static final String IMPORT_SCENE_UNDO_LABEL = "Turboism Import Scene From Animation";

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

    static final long MAX_MOTION_IMPORT_BYTES = MtnMotionNormalizer.MAX_MTN_BYTES;
    static final int MAX_MOTION_JSON_DEPTH = 64;
    static final int SUPPORTED_MOTION3_VERSION = 3;
    static final int MOTION_IMPORT_READ_CHUNK = 8192;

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
    static final int FILTER_COMPLEX_SCRIPT_THRESHOLD =
            VerifiedMediaExportCommandExecutor.FILTER_COMPLEX_SCRIPT_THRESHOLD;
    static final String SCENE_MOVIE_INFO = "cubism.editor-command.file.scene.movie-info";
    static final String MOVIE_INFO_FPS = "cubism.editor-command.file.movie-info.fps";
    static final String MOVIE_INFO_DURATION = "cubism.editor-command.file.movie-info.duration";
    static final String MOVIE_INFO_SET_BEZIER_RESTRICTED =
            "cubism.editor-command.file.movie-info.set-bezier-restricted";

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
    static final String PART_PACKAGE_ART_MESH_SOURCE = "cubism.editor-command.file.part-package.art-mesh-source";
    static final String PART_PACKAGE_DEFORMER_SOURCE = "cubism.editor-command.file.part-package.deformer-source";
    static final String PART_PACKAGE_ART_PATH_SOURCE = "cubism.editor-command.file.part-package.art-path-source";
    static final String PART_PACKAGE_DRAWABLE_SOURCE = "cubism.editor-command.file.part-package.drawable-source";
    static final String PART_PACKAGE_DRAWABLE_GUID = "cubism.editor-command.file.part-package.drawable-guid";
    static final String PART_PACKAGE_GLUE_SOURCE = "cubism.editor-command.file.part-package.glue-source";
    static final String PART_PACKAGE_CONTROLLER_EXTENSION =
            "cubism.editor-command.file.part-package.controller-extension";
    static final String PART_PACKAGE_ART_PATH_BINDING_EXTENSION =
            "cubism.editor-command.file.part-package.art-path-binding-extension";
    static final String PART_PACKAGE_EDIT_MODE_CURRENT_MODEL =
            "cubism.editor-command.file.part-package.edit-mode-current-model";
    static final String PART_PACKAGE_EDIT_MODE_DOC = "cubism.editor-command.file.part-package.edit-mode-doc";
    static final String PART_PACKAGE_EDIT_MODE_BEGIN_EDIT =
            "cubism.editor-command.file.part-package.edit-mode-begin-edit";
    static final String PART_PACKAGE_EDIT_MODE_END_EDIT = "cubism.editor-command.file.part-package.edit-mode-end-edit";
    static final String PART_PACKAGE_DOC_FILE_INSTANCE_GUID =
            "cubism.editor-command.file.part-package.doc-file-instance-guid";
    static final String PART_PACKAGE_GROUP_UNDO_PLUS_ASSIGN =
            "cubism.editor-command.file.part-package.group-undo-plus-assign";
    static final String PART_PACKAGE_GROUP_UNDO_UNDO = "cubism.editor-command.file.part-package.group-undo-undo";
    static final String PART_PACKAGE_MODEL_REINIT = "cubism.editor-command.file.part-package.model-reinit";
    static final String PART_PACKAGE_MODEL_PARAMETER_SET =
            "cubism.editor-command.file.part-package.model-parameter-set";
    static final String PART_PACKAGE_MODEL_ALL_ART_MESHES =
            "cubism.editor-command.file.part-package.model-all-art-meshes";
    static final String PART_PACKAGE_MODEL_ALL_ART_PATHS =
            "cubism.editor-command.file.part-package.model-all-art-paths";
    static final String PART_PACKAGE_MODEL_ALL_OBJECTS = "cubism.editor-command.file.part-package.model-all-objects";
    static final String PART_PACKAGE_CONTROLLABLE_GET_GUID =
            "cubism.editor-command.file.part-package.controllable-get-guid";
    static final String PART_PACKAGE_MODEL_SOURCE_SETUP = "cubism.editor-command.file.part-package.model-source-setup";
    static final String PART_PACKAGE_MODEL_SOURCE_UPDATE_INSTANCES =
            "cubism.editor-command.file.part-package.model-source-update-instances";
    static final String PART_PACKAGE_MODEL_SOURCE_ALL_ART_PATHS =
            "cubism.editor-command.file.part-package.model-source-all-art-paths";
    static final String PART_PACKAGE_MODEL_SOURCE_BRUSH_SETTING =
            "cubism.editor-command.file.part-package.model-source-brush-setting";
    static final String PART_PACKAGE_MODEL_SOURCE_TEXTURE_MANAGER =
            "cubism.editor-command.file.part-package.model-source-texture-manager";
    static final String PART_PACKAGE_MODEL_HANDLER_APPLY_DEFORMERS =
            "cubism.editor-command.file.part-package.model-handler-apply-deformers";
    static final String PART_PACKAGE_MODEL_HANDLER_APPLY_PARAM =
            "cubism.editor-command.file.part-package.model-handler-apply-param";
    static final String PART_PACKAGE_DATA_FILE_INSTANCE_GUID =
            "cubism.editor-command.file.part-package.data-file-instance-guid";
    static final String PART_PACKAGE_DATA_IS_CONSUMED = "cubism.editor-command.file.part-package.data-is-consumed";
    static final String PART_PACKAGE_DATA_SET_CONSUMED = "cubism.editor-command.file.part-package.data-set-consumed";
    static final String PART_PACKAGE_DATA_CHANGED_IMAGE_GUID_MAP =
            "cubism.editor-command.file.part-package.data-changed-image-guid-map";
    static final String PART_PACKAGE_DATA_REMAP_IMAGE_GUID =
            "cubism.editor-command.file.part-package.data-remap-image-guid";
    static final String PART_PACKAGE_COMPANION_IMPORT_BRUSHES =
            "cubism.editor-command.file.part-package.companion-import-brushes";
    static final String PART_PACKAGE_COMPANION_COLLECT_PARENT_DEFORMERS =
            "cubism.editor-command.file.part-package.companion-collect-parent-deformers";
    static final String PART_PACKAGE_COMPANION_COLLECT_PARENT_PARTS =
            "cubism.editor-command.file.part-package.companion-collect-parent-parts";
    static final String PART_PACKAGE_COMPANION_IMPORT_PARAM_GROUPS =
            "cubism.editor-command.file.part-package.companion-import-param-groups";
    static final String PART_PACKAGE_COMPANION_IMPORT_PARAMS =
            "cubism.editor-command.file.part-package.companion-import-params";
    static final String PART_PACKAGE_COMPANION_INSERT_OBJECT =
            "cubism.editor-command.file.part-package.companion-insert-object";
    static final String PART_PACKAGE_COMPANION_INSERT_TARGET_DEFORMERS =
            "cubism.editor-command.file.part-package.companion-insert-target-deformers";
    static final String PART_PACKAGE_COMPANION_WRAP_ROOT_DEFORMER =
            "cubism.editor-command.file.part-package.companion-wrap-root-deformer";
    static final String PART_PACKAGE_COMPANION_RESOLVE_DRAWABLE_GUID =
            "cubism.editor-command.file.part-package.companion-resolve-drawable-guid";
    static final String PART_PACKAGE_REMAPPER_CREATE = "cubism.editor-command.file.part-package.remapper-create";
    static final String PART_PACKAGE_REMAPPER_GUID_MAP = "cubism.editor-command.file.part-package.remapper-guid-map";
    static final String PART_PACKAGE_REMAPPER_RECORD_ID = "cubism.editor-command.file.part-package.remapper-record-id";
    static final String PART_PACKAGE_REMAPPER_RECORD_GUID =
            "cubism.editor-command.file.part-package.remapper-record-guid";
    static final String PART_PACKAGE_REMAPPER_APPLY_ID = "cubism.editor-command.file.part-package.remapper-apply-id";
    static final String PART_PACKAGE_REMAPPER_REGENERATE_GUID =
            "cubism.editor-command.file.part-package.remapper-regenerate-guid";
    static final String PART_PACKAGE_CLIPBOARD_CTX_BEGIN =
            "cubism.editor-command.file.part-package.clipboard-ctx-begin";
    static final String PART_PACKAGE_CLIPBOARD_CTX_END = "cubism.editor-command.file.part-package.clipboard-ctx-end";
    static final String PART_PACKAGE_ID_TABLE_ADD = "cubism.editor-command.file.part-package.id-table-add";
    static final String PART_PACKAGE_ID_TABLE_CONTAINS = "cubism.editor-command.file.part-package.id-table-contains";
    static final String PART_PACKAGE_ID_TABLE_CREATE_UNIQUE =
            "cubism.editor-command.file.part-package.id-table-create-unique";
    static final String PART_PACKAGE_PARAM_GET_GUID = "cubism.editor-command.file.part-package.param-get-guid";
    static final String PART_PACKAGE_DEFORMER_ID_CREATE = "cubism.editor-command.file.part-package.deformer-id-create";
    static final String PART_PACKAGE_DEFORMER_GUID_CREATE =
            "cubism.editor-command.file.part-package.deformer-guid-create";
    static final String PART_PACKAGE_DEFORMER_GUID_COMPANION =
            "cubism.editor-command.file.part-package.deformer-guid-companion";
    static final String PART_PACKAGE_DEFORMER_GUID_NONE = "cubism.editor-command.file.part-package.deformer-guid-none";
    static final String PART_PACKAGE_DEFORMER_SET_ID = "cubism.editor-command.file.part-package.deformer-set-id";
    static final String PART_PACKAGE_DEFORMER_SET_GUID = "cubism.editor-command.file.part-package.deformer-set-guid";
    static final String PART_PACKAGE_OBJECT_GET_PARENT = "cubism.editor-command.file.part-package.object-get-parent";
    static final String PART_PACKAGE_OBJECT_SET_PARENT = "cubism.editor-command.file.part-package.object-set-parent";
    static final String PART_PACKAGE_OBJECT_SET_TARGET_DEFORMER_GUID =
            "cubism.editor-command.file.part-package.object-set-target-deformer-guid";
    static final String PART_PACKAGE_OBJECT_SETUP = "cubism.editor-command.file.part-package.object-setup";
    static final String PART_PACKAGE_OBJECT_GET_LOCAL_NAME =
            "cubism.editor-command.file.part-package.object-get-local-name";
    static final String PART_PACKAGE_OBJECT_SET_LOCAL_NAME =
            "cubism.editor-command.file.part-package.object-set-local-name";
    static final String PART_PACKAGE_OBJECT_GET_EXTENSIONS =
            "cubism.editor-command.file.part-package.object-get-extensions";
    static final String PART_PACKAGE_PART_INDEX_OF = "cubism.editor-command.file.part-package.part-index-of";
    static final String PART_PACKAGE_PART_REMOVE_ALL_CHILDREN =
            "cubism.editor-command.file.part-package.part-remove-all-children";
    static final String PART_PACKAGE_DRAWABLE_CLIP_GUIDS =
            "cubism.editor-command.file.part-package.drawable-clip-guids";
    static final String PART_PACKAGE_GLUE_GET_TARGET_A = "cubism.editor-command.file.part-package.glue-get-target-a";
    static final String PART_PACKAGE_GLUE_GET_TARGET_B = "cubism.editor-command.file.part-package.glue-get-target-b";
    static final String PART_PACKAGE_GLUE_SET_TARGET_A = "cubism.editor-command.file.part-package.glue-set-target-a";
    static final String PART_PACKAGE_GLUE_SET_TARGET_B = "cubism.editor-command.file.part-package.glue-set-target-b";
    static final String PART_PACKAGE_CONTROLLER_SUB_GUIDS =
            "cubism.editor-command.file.part-package.controller-sub-guids";
    static final String PART_PACKAGE_CONTROLLER_SET_NEED_BIND =
            "cubism.editor-command.file.part-package.controller-set-need-bind";
    static final String PART_PACKAGE_ART_MESH_TEXTURE_INPUT_EXT =
            "cubism.editor-command.file.part-package.art-mesh-texture-input-ext";
    static final String PART_PACKAGE_TEXTURE_INPUT_EXT_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-input-ext-model-image";
    static final String PART_PACKAGE_TEXTURE_INPUT_MODEL_IMAGE_GUID =
            "cubism.editor-command.file.part-package.texture-input-model-image-guid";
    static final String PART_PACKAGE_TEXTURE_MANAGER_GET_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-manager-get-model-image";
    static final String PART_PACKAGE_TEXTURE_MANAGER_GET_HANDLER =
            "cubism.editor-command.file.part-package.texture-manager-get-handler";
    static final String PART_PACKAGE_TEXTURE_MANAGER_SWITCH_TO_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-manager-switch-to-model-image";
    static final String PART_PACKAGE_MODEL_IMAGE_LAYER_INPUT_DATA =
            "cubism.editor-command.file.part-package.model-image-layer-input-data";
    static final String PART_PACKAGE_MODEL_IMAGE_GET_GROUP =
            "cubism.editor-command.file.part-package.model-image-get-group";
    static final String PART_PACKAGE_MODEL_IMAGE_GET_GUID =
            "cubism.editor-command.file.part-package.model-image-get-guid";
    static final String PART_PACKAGE_LAYER_INPUT_DATA_GET_LAYER =
            "cubism.editor-command.file.part-package.layer-input-data-get-layer";
    static final String PART_PACKAGE_LAYER_ENTRY_GET_GUID =
            "cubism.editor-command.file.part-package.layer-entry-get-guid";
    static final String PART_PACKAGE_TEXTURE_BINDER_INSTANCE =
            "cubism.editor-command.file.part-package.texture-binder-instance";
    static final String PART_PACKAGE_TEXTURE_BINDER_APPLY =
            "cubism.editor-command.file.part-package.texture-binder-apply";
    static final String PART_PACKAGE_IMAGE_GROUP_REGISTRAR_CREATE =
            "cubism.editor-command.file.part-package.image-group-registrar-create";
    static final String PART_PACKAGE_IMAGE_GROUP_REGISTRAR_APPLY =
            "cubism.editor-command.file.part-package.image-group-registrar-apply";
    static final String PART_PACKAGE_ATLAS_ENTRY_FILTER_CREATE =
            "cubism.editor-command.file.part-package.atlas-entry-filter-create";
    static final String PART_PACKAGE_ATLAS_ENTRY_FILTER_TEST =
            "cubism.editor-command.file.part-package.atlas-entry-filter-test";
    static final String PART_PACKAGE_ATLAS_GUID_CREATE = "cubism.editor-command.file.part-package.atlas-guid-create";
    static final String PART_PACKAGE_ATLAS_SET_GUID = "cubism.editor-command.file.part-package.atlas-set-guid";
    static final String PART_PACKAGE_ATLAS_GET_MODEL_IMAGES =
            "cubism.editor-command.file.part-package.atlas-get-model-images";
    static final String PART_PACKAGE_ATLAS_SETUP = "cubism.editor-command.file.part-package.atlas-setup";
    static final String PART_PACKAGE_ATLAS_ENTRY_GET_GUID =
            "cubism.editor-command.file.part-package.atlas-entry-get-guid";
    static final String PART_PACKAGE_ATLAS_ENTRY_SET_GUID =
            "cubism.editor-command.file.part-package.atlas-entry-set-guid";
    static final String PART_PACKAGE_TEXTURE_HANDLER_ADD_ATLAS =
            "cubism.editor-command.file.part-package.texture-handler-add-atlas";
    static final String PART_PACKAGE_TEXTURE_HANDLER_REBUILD_ATLASES =
            "cubism.editor-command.file.part-package.texture-handler-rebuild-atlases";
    static final String PART_PACKAGE_TEXTURE_HANDLER_UPDATE_TEXTURES =
            "cubism.editor-command.file.part-package.texture-handler-update-textures";
    static final String PART_PACKAGE_ART_PATH_KEYFORMS = "cubism.editor-command.file.part-package.art-path-keyforms";
    static final String PART_PACKAGE_ART_PATH_DEFAULT_KEYFORM =
            "cubism.editor-command.file.part-package.art-path-default-keyform";
    static final String PART_PACKAGE_ART_PATH_FORM_POSITIONS =
            "cubism.editor-command.file.part-package.art-path-form-positions";
    static final String PART_PACKAGE_ART_PATH_POINT_GET_ID =
            "cubism.editor-command.file.part-package.art-path-point-get-id";
    static final String PART_PACKAGE_ART_PATH_POINT_SET_ID =
            "cubism.editor-command.file.part-package.art-path-point-set-id";
    static final String PART_PACKAGE_ART_PATH_POINT_GET_OWNER =
            "cubism.editor-command.file.part-package.art-path-point-get-owner";
    static final String PART_PACKAGE_ART_PATH_POINT_SET_OWNER =
            "cubism.editor-command.file.part-package.art-path-point-set-owner";
    static final String PART_PACKAGE_ART_PATH_POINT_GUID_CREATE =
            "cubism.editor-command.file.part-package.art-path-point-guid-create";
    static final String PART_PACKAGE_BRUSH_SETTING_REPLACE_GUID =
            "cubism.editor-command.file.part-package.brush-setting-replace-guid";
    static final String PART_PACKAGE_ART_PATH_BINDING_MAP =
            "cubism.editor-command.file.part-package.art-path-binding-map";
    static final String PART_PACKAGE_ART_PATH_BINDING_REMAPPER_CREATE =
            "cubism.editor-command.file.part-package.art-path-binding-remapper-create";
    static final String PART_PACKAGE_ART_PATH_BINDING_REMAPPER_APPLY =
            "cubism.editor-command.file.part-package.art-path-binding-remapper-apply";
    static final String PART_PACKAGE_MORPH_TARGET_REFRESH_CREATE =
            "cubism.editor-command.file.part-package.morph-target-refresh-create";
    static final String PART_PACKAGE_MORPH_TARGET_REFRESH_RUN =
            "cubism.editor-command.file.part-package.morph-target-refresh-run";
    static final String PART_PACKAGE_MORPH_TARGET_VALIDATE_CREATE =
            "cubism.editor-command.file.part-package.morph-target-validate-create";
    static final String PART_PACKAGE_MORPH_TARGET_VALIDATE_RUN =
            "cubism.editor-command.file.part-package.morph-target-validate-run";
    static final String PART_PACKAGE_CARRAYLIST_CREATE = "cubism.editor-command.file.part-package.carraylist-create";
    static final String PART_PACKAGE_ALIAS_SOURCE = "cubism.editor-command.file.part-package.alias-source";
    static final String PART_PACKAGE_ALIAS_GET_REF_GUID = "cubism.editor-command.file.part-package.alias-get-ref-guid";
    static final String PART_PACKAGE_ALIAS_SET_REF_GUID = "cubism.editor-command.file.part-package.alias-set-ref-guid";

    static final long MAX_PART_PACKAGE_BYTES = 256L * 1024L * 1024L;
    static final String PART_PACKAGE_EXPORT_LABEL = "Cubism part package export";
    static final String PART_PACKAGE_IMPORT_LABEL = "Cubism part package import";

    static final String TRACK_SOURCE_GUID = "cubism.editor-model.track-source.guid";
    static final String TRACK_SOURCE_NAME = "cubism.editor-model.track-source.name";
    static final String GUID_VALUE = "cubism.editor-model.guid.value";
    static final String CSV_MODEL_IDS_OP = "cubism.file.csv-import-model-ids";
    static final String CSV_PARAM_IDS_OP = "cubism.file.csv-import-model-ids-parameter";
    static final String DEFAULT_TEMPLATE_BASE_NAME = "template";
    static final String TEMPLATE_THUMBNAIL_FILE = "thumbnail.png";

    final VerifiedMemberResolver resolver;
    final VerifiedMemberResolver editorModelResolver;
    final String appInstanceAlias;
    final ActiveSceneContextResolver sceneContext;
    final EditorAuthoringWriter authoringWriter;
    final Consumer<File> templateApplier;
    final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter;
    final MotionImportIo motionImportIo;
    final java.util.function.Supplier<AnimationResourceLifecycleEvents> animationResourceLifecycleEventsSupplier;

    private final VerifiedPartPackageCommandExecutor partPackages = new VerifiedPartPackageCommandExecutor(this);
    final VerifiedMotionCommandExecutor motions = new VerifiedMotionCommandExecutor(this);
    private final VerifiedMediaExportCommandExecutor mediaExports = new VerifiedMediaExportCommandExecutor(this);
    private final VerifiedSnapshotCommandExecutor snapshots = new VerifiedSnapshotCommandExecutor(this);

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
        return partPackages.exportModelPartPackage(command);
    }

    EditorCommandResult importModelPartPackage(final ResolvedEditorFileCommand command) {
        return partPackages.importModelPartPackage(command);
    }

    PartPackageSummary inspectModelPartPackage(final Path file) {
        return partPackages.inspectModelPartPackage(file);
    }

    EditorCommandResult csvExportModelIds(final ResolvedEditorFileCommand command) {
        return snapshots.csvExportModelIds(command);
    }

    EditorCommandResult csvImportModelIds(final ResolvedEditorFileCommand command) {
        return snapshots.csvImportModelIds(command);
    }

    EditorCommandResult csvExportModelIdsParameter(final ResolvedEditorFileCommand command) {
        return snapshots.csvExportModelIdsParameter(command);
    }

    EditorCommandResult csvImportModelIdsParameter(final ResolvedEditorFileCommand command) {
        return snapshots.csvImportModelIdsParameter(command);
    }

    EditorCommandResult importSceneFromAnimation(final ResolvedEditorFileCommand command) {
        return snapshots.importSceneFromAnimation(command);
    }

    EditorCommandResult exportAsTemplate(final ResolvedEditorFileCommand command) {
        return snapshots.exportAsTemplate(command);
    }

    EditorCommandResult exportEmbeddedModel(final ResolvedEditorFileCommand command) {
        return snapshots.exportEmbeddedModel(command);
    }

    EditorCommandResult exportMotion(final ResolvedEditorFileCommand command) {
        return motions.exportMotion(command);
    }

    EditorCommandResult importMotion(final ResolvedEditorFileCommand command) {
        return motions.importMotion(command);
    }

    static VerifiedMotionCommandExecutor.MotionJsonPreflight preflightMotionJson(final Reader source)
            throws IOException {
        return VerifiedMotionCommandExecutor.preflightMotionJson(source);
    }

    EditorCommandResult exportPhysicsSettings(final ResolvedEditorFileCommand command) {
        return snapshots.exportPhysicsSettings(command);
    }

    EditorCommandResult modelingTemplate(final ResolvedEditorFileCommand command) {
        return snapshots.modelingTemplate(command);
    }

    EditorCommandResult replaceModel(final ResolvedEditorFileCommand command) {
        return snapshots.replaceModel(command);
    }

    EditorCommandResult replaceModelResource(final ResolvedEditorFileCommand command) {
        return snapshots.replaceModelResource(command);
    }

    EditorCommandResult exportSceneAsPngSequence(final ResolvedEditorFileCommand command) {
        return mediaExports.exportSceneAsPngSequence(command);
    }

    EditorCommandResult exportSceneAsAnimatedGif(final ResolvedEditorFileCommand command) {
        return mediaExports.exportSceneAsAnimatedGif(command);
    }

    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        return mediaExports.exportSceneAsVideo(command);
    }

    VideoRenderStaging renderVideoFramesOnEdt(final ResolvedEditorFileCommand command) {
        return mediaExports.renderVideoFramesOnEdt(command);
    }

    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        return mediaExports.encodeRenderedVideoOffEdt(command, staging);
    }

    EditorCommandResult createSceneFromSounds(final List<File> soundFiles, final Optional<String> targetSceneName) {
        return mediaExports.createSceneFromSounds(soundFiles, targetSceneName);
    }

    static int computeOutputFrameCount(final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        return VerifiedMediaExportCommandExecutor.computeOutputFrameCount(sceneTotalFrames, sceneFps, outputFps);
    }

    static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        return VerifiedMediaExportCommandExecutor.mapOutputFrameToSceneFrame(
                outputIndex, startFrame, endFrame, sceneFps, outputFps);
    }

    static List<VolumeEnvelopePoint> compressCollinearEnvelope(final double[] samples, final double sceneFps) {
        return VerifiedMediaExportCommandExecutor.compressCollinearEnvelope(samples, sceneFps);
    }

    static String buildPiecewiseVolumeExpression(final List<VolumeEnvelopePoint> points) {
        return VerifiedMediaExportCommandExecutor.buildPiecewiseVolumeExpression(points);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double fps,
            final int startFrame,
            final int totalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        return VerifiedMediaExportCommandExecutor.buildVideoEncodeCommand(
                tempDir, outputFile, fps, startFrame, totalFrames, options, audioTracks);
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
        return VerifiedMediaExportCommandExecutor.buildVideoEncodeCommand(
                tempDir, outputFile, outputFps, sceneFps, startFrame, sceneTotalFrames, options, audioTracks);
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames) {
        return VerifiedMediaExportCommandExecutor.buildAudioFilterComplex(
                audioTracks, fps, exportStartFrame, totalFrames);
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames,
            final double outputDurationSec) {
        return VerifiedMediaExportCommandExecutor.buildAudioFilterComplex(
                audioTracks, fps, exportStartFrame, totalFrames, outputDurationSec);
    }

    interface MotionImportIo {

        /** File-system backed port used by production dispatch. */
        MotionImportIo FILE_SYSTEM = new MotionImportIo() {

            @Override
            public Reader openSource(final Path sourcePath) throws IOException {
                return Files.newBufferedReader(sourcePath, StandardCharsets.UTF_8);
            }

            @Override
            public Path writeTemporaryMotion(final String motion3Json) throws IOException {
                try (TempFiles.Handle temporary = TempFiles.create("turboism-mtn-import-", ".motion3.json")) {
                    Files.writeString(temporary.path(), motion3Json, StandardCharsets.UTF_8);
                    return temporary.retain();
                }
            }

            @Override
            public void discardTemporaryMotion(final Path temporary) {
                TempFiles.deleteQuietly(temporary);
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
            List<VideoAudioTrackSnapshot> audioTracks,
            List<StagedVideoScene<VideoAudioTrackSnapshot>> batchScenes) {
        VideoRenderStaging {
            audioTracks = audioTracks == null ? List.of() : List.copyOf(audioTracks);
            batchScenes = batchScenes == null ? List.of() : List.copyOf(batchScenes);
        }

        static VideoRenderStaging immediate(final EditorCommandResult result) {
            return new VideoRenderStaging(result, null, 0.0, 0.0, 0, 0, null, List.of(), List.of());
        }
    }

    EditorAuthoringTransactionCoordinator authoringCoordinator() {
        return authoringWriter == null ? null : authoringWriter.coordinator();
    }

    Object appInstance() {
        return CommandAppInstanceRouting.invokeAppInstance(callSites(resolver), resolver, appInstanceAlias);
    }

    record ActiveModelingContext(Object viewContext, Object modelingDocument, Object modelSource) {}

    ActiveModelingContext activeModelingContext() {
        final Object app = appInstance();
        if (app == null) return null;
        final Object viewContext =
                callSites(resolver).canvasCurrentViewContext().invoke(app);
        if (viewContext == null
                || !callSites(resolver).canvasModelingViewClass().isInstance(viewContext)) {
            return null;
        }
        final Object doc = callSites(resolver).canvasModelingDoc().invoke(viewContext);
        if (doc == null) return null;
        final Object source = callSites(resolver).canvasModelSource().invoke(doc);
        if (source == null) return null;
        return new ActiveModelingContext(viewContext, doc, source);
    }

    Object activeModelSource() {
        final ActiveModelingContext ctx = activeModelingContext();
        return ctx == null ? null : ctx.modelSource();
    }

    Object activeSceneDocument() {
        return sceneContext.activeSceneDocument();
    }

    Object activeSceneMovieInfo(final Object sceneDoc) {
        if (sceneDoc == null) return null;
        final Object animation = sceneContext.animation(sceneDoc);
        if (animation == null) return null;
        final GeneratedCommandCallSites sites = callSites(resolver);
        final Object scene = sites.fileAnimationCurrentScene().invoke(animation);
        if (scene == null) return null;
        return sites.fileSceneMovieInfo().invoke(scene);
    }

    Object resolveMotionExportableTrack(final EditorModelTrackTarget target) {
        return resolveTrackByClass(TRACK_MOTION_EXPORTABLE, target);
    }

    Object resolveLive2DModelTrack(final EditorModelTrackTarget target) {
        return resolveTrackByClass(TRACK_LIVE2D_MODEL, target);
    }

    Object resolveTrackByClass(final String trackClassAlias, final EditorModelTrackTarget target) {
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return null;
        final Object animation = sceneContext.animation(sceneDoc);
        if (animation == null) return null;
        final Object scene = callSites(resolver).fileAnimationCurrentScene().invoke(animation);
        return VerifiedMotionCommandExecutor.resolveTrackByClassInScene(this, scene, trackClassAlias, target);
    }

    boolean matchesTrackId(final Object track, final String wanted) {
        if (editorModelResolver == null) return false;
        if (editorModelResolver.hasAlias(TRACK_SOURCE_GUID)) {
            final Object rawGuid =
                    callSites(editorModelResolver).trackSourceGuid().invoke(track);
            if (rawGuid instanceof String guidText && wanted.equals(guidText)) {
                return true;
            }
            if (rawGuid != null && editorModelResolver.hasAlias(GUID_VALUE)) {
                final Object unwrapped =
                        callSites(editorModelResolver).guidValue().invoke(rawGuid);
                if (unwrapped instanceof String guidText && wanted.equals(guidText)) {
                    return true;
                }
            }
        }
        if (editorModelResolver.hasAlias(TRACK_SOURCE_NAME)) {
            final Object rawName =
                    callSites(editorModelResolver).trackSourceName().invoke(track);
            if (rawName instanceof String nameText && wanted.equals(nameText)) {
                return true;
            }
        }
        return false;
    }

    boolean admit(final ResolvedEditorFileCommand command) {
        return EditorFileUsePointGuard.admit(command).allowed();
    }

    boolean hasAll(final String... aliases) {
        for (String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    static boolean hasAllIn(final VerifiedMemberResolver targetResolver, final Set<String> aliases) {
        for (String alias : aliases) {
            if (!targetResolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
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

    static EditorCommandResult executed(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
    }

    static EditorCommandResult rejected(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
    }

    static EditorCommandResult invalidState(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
    }

    static EditorCommandResult unavailable(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
    }

    static EditorCommandResult unsupportedVersion(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId());
    }

    static EditorCommandResult failed(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
    }

    private final java.util.Map<VerifiedMemberResolver, GeneratedCommandCallSites> callSitesByResolver =
            new java.util.IdentityHashMap<>();
    private final java.util.Map<VerifiedMemberResolver, GeneratedCommandMotionImportCallSites>
            motionImportCallSitesByResolver = new java.util.IdentityHashMap<>();

    synchronized GeneratedCommandCallSites callSites(final VerifiedMemberResolver targetResolver) {
        return callSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), r -> GeneratedCommandCallSites.bind(r));
    }

    synchronized GeneratedCommandMotionImportCallSites motionImportCallSites(final VerifiedMemberResolver r) {
        return motionImportCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(r, "resolver"), GeneratedCommandMotionImportCallSites::bind);
    }

    @Override
    public synchronized void close() {
        RuntimeException first = null;
        final List<AutoCloseable> toClose = new ArrayList<>();
        toClose.addAll(motionImportCallSitesByResolver.values());
        toClose.addAll(callSitesByResolver.values());
        toClose.add(motions);
        toClose.add(sceneContext);
        motionImportCallSitesByResolver.clear();
        callSitesByResolver.clear();
        for (final AutoCloseable item : toClose) {
            try {
                item.close();
            } catch (Exception failure) {
                final RuntimeException re =
                        failure instanceof RuntimeException r ? r : new IllegalStateException(failure);
                if (first == null) first = re;
                else first.addSuppressed(re);
            }
        }
        if (first != null) throw first;
    }
}
