package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.TempFiles;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.json.Json;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/**
 * Session-bound bridge implementing {@link ModelTemplateService} over Cubism's native Model
 * Template library and non-interactive template application engine, routing mutating merges
 * through {@link EditorAuthoringWriter}.
 */
public final class NativeModelTemplateBridge implements ModelTemplateService {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";

    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String MODEL_VIEW = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String COMPANION = "Companion";
    private static final String INSTANCE_GETTER = hostSymbol("instanceGetter");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String GET_DOC = "getDoc";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String ALL_DEFORMERS = "getAllDeformers";
    private static final String ALL_PARAMETERS = "getAllParameters";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String GET_GUID = "getGuid";
    private static final String SET_NAME = hostSymbol("sceneBlending.nameSetter");
    private static final String SAVE_MODEL = hostSymbol("cModelSource.saveModel");
    private static final String GET_TEXTURE_MANAGER = "getTextureManager";
    private static final String CHANGE_TO_MODEL_IMAGE =
            hostSymbol("textureManager.changeModelTextureInputToModelImage");
    private static final String RENDERED_IMAGE_DEFAULT = "getRenderedImage$default";
    private static final String WRITE_PNG = hostSymbol("cWritableImage.writeImageAsPng");
    private static final String IS_EDITING = "isEditing";

    private static final String LOCAL_PREFIX = "local:";
    private static final String OFFICIAL_PREFIX = "official:";
    private static final String CMO3_SUFFIX = ".cmo3";
    private static final String JSON_SUFFIX = ".json";
    private static final String PNG_SUFFIX = ".png";
    private static final String THUMBNAIL_FILE = "thumbnail.png";
    private static final String TEMPLATE_MODEL_LABEL = "template model";
    private static final String OPERATION_ID = "cubism.template.apply";
    private static final String REFUSAL_LABEL = "ModelTemplate.apply";
    private static final String CREATE_REFUSAL_LABEL = "ModelTemplate.create";
    private static final String EXPORT_REFUSAL_LABEL = "ModelTemplate.export";
    private static final String UNDO_LABEL = "Turboism Apply Template";
    private static final String TEMP_IMPORT_PREFIX = "turboism-template-import-";
    private static final String TEMP_EXPORT_PREFIX = ".turboism-template-export-";
    private static final String LEGACY_DST_LABEL = "Dst";
    private static final String LEGACY_SRC_LABEL = "Src";
    private static final int LEGACY_DST_SIZE = 1500;
    private static final int LEGACY_SRC_SIZE = 1200;
    private static final int MAX_NAME_LENGTH = 120;
    private static final int MAX_IMPORT_BYTES = 128 * 1024 * 1024;
    private static final int RENDER_DEFAULT_MASK = 31;
    private static final Pattern INVALID_NAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    private static final Set<EditorRefreshRequirement> TEMPLATE_APPLY_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_SETUP_AND_VERIFY,
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.PARAMETER_STRUCTURE,
            EditorRefreshRequirement.INSPECTOR,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private static final String KEY_FORMAT_VERSION = "FormatVersion";
    private static final String KEY_MODEL_VERSION = "ModelVersion";
    private static final String KEY_NAME = "Name";
    private static final String KEY_BASE_MODEL = "BaseModel";
    private static final String KEY_THUMBNAIL = "Thumbnail";
    private static final String KEY_DESCRIPTION = "Description";
    private static final String KEY_AUTHOR = "Author";
    private static final String KEY_ATTACHMENTS = "AttachmentFiles";

    private static final String UNAVAILABLE = "Native Model Template service is unavailable";
    private static final String WRONG_THREAD = "Model Template operations require the Editor UI thread";
    private static final String NO_ACTIVE_MODEL = "No active modeling document is available";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String INVALID_NAME =
            "Template name must be nonblank and contain only safe filename characters";
    private static final String TEMPLATE_EXISTS = "A local template with this name already exists";
    private static final String TEMPLATE_NOT_FOUND = "The requested model template does not exist";
    private static final String OFFICIAL_READONLY = "Official model templates cannot be deleted";
    private static final String INVALID_CMO3 = "The provided .cmo3 payload is empty, oversized, or invalid";
    private static final String INVALID_MAPPING = "Template ArtMesh mapping references an unknown ArtMesh ID";
    private static final String HOST_FAILURE = "Native Model Template invocation failed";

    private static final ReflectCaches.PerClassLoaderCache<LoaderHandles> HANDLES_CACHE =
            ReflectCaches.perClassLoader(LoaderHandles::new);

    private final ClassLoader hostLoader;
    private final String cubismVersion;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private volatile ModelTemplateLifecycleEvents lifecycleEvents;
    private volatile LoaderHandles cachedHandles;

    /**
     * Creates a session-bound Model Template bridge backed by the verified host classloader and
     * the session's authoring writer and transaction coordinator.
     *
     * @param hostLoader verified host classloader
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     */
    public NativeModelTemplateBridge(
            final ClassLoader hostLoader,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this(hostLoader, null, authoringWriter, authoringCoordinator, new ModelTemplateLifecycleEvents());
    }

    /**
     * Creates a session-bound Model Template bridge backed by the verified host classloader,
     * admitted Cubism version, and the session's authoring writer and transaction coordinator.
     *
     * @param hostLoader verified host classloader
     * @param cubismVersion admitted Cubism host version, or {@code null} when unspecified
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     */
    public NativeModelTemplateBridge(
            final ClassLoader hostLoader,
            final String cubismVersion,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this(hostLoader, cubismVersion, authoringWriter, authoringCoordinator, new ModelTemplateLifecycleEvents());
    }

    /**
     * Creates a session-bound Model Template bridge with lifecycle event publication.
     *
     * @param hostLoader verified host classloader
     * @param cubismVersion admitted Cubism host version, or {@code null} when unspecified
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     * @param lifecycleEvents publisher for {@link ModelTemplateLifecycleEvent}
     */
    public NativeModelTemplateBridge(
            final ClassLoader hostLoader,
            final String cubismVersion,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final ModelTemplateLifecycleEvents lifecycleEvents) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.cubismVersion = cubismVersion;
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
    }

    /**
     * Binds the session-owned lifecycle event publisher for model template operations.
     *
     * @param events publisher owned by the host session
     */
    public void bindLifecycleEvents(final ModelTemplateLifecycleEvents events) {
        this.lifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /** Lists local and official templates from Cubism's managed template directories. */
    @Override
    public ModelTemplateService.TemplateCatalog list() {
        try {
            final NativeModelTemplateResolver.ResolvedDirectories dirs =
                    NativeModelTemplateResolver.resolveDirectories(this.hostLoader, this.cubismVersion);
            final Path localRoot = toPath(invoke(dirs.localDirMethod(), dirs.singleton()));
            final Path officialRoot = dirs.officialDirMethod() == null
                    ? null
                    : toPath(invoke(dirs.officialDirMethod(), dirs.singleton()));
            return new ModelTemplateService.TemplateCatalog(true, scanLibraries(localRoot, officialRoot));
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return ModelTemplateService.unavailable().list();
        }
    }

    /** Exports the active modeling document into Cubism's local template library without dialogs. */
    @Override
    public ModelTemplateService.TemplateEntry create(final ModelTemplateService.CreateRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        final String safeName = validateTemplateName(request.name());
        final String canonicalId = LOCAL_PREFIX + safeName;
        authoringCoordinator.requireNoAmbientTransaction(CREATE_REFUSAL_LABEL);
        final Optional<String> vetoReason =
                lifecycleEvents.veto(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Model template creation was vetoed: " + vetoReason.orElseThrow());
        }
        lifecycleEvents.before(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
        boolean succeeded = false;
        try {
            final HostContext ctx = hostContext();
            if (Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING))) {
                throw new IllegalStateException(BUSY);
            }
            final Path localRoot = ensureDirectory(toPath(invoke(
                    ctx.api().directories().localDirMethod(),
                    ctx.api().directories().singleton())));
            final Path templateDir = resolveChildDirectory(localRoot, safeName);
            if (Files.exists(templateDir)) {
                if (!request.overwrite()) {
                    throw new IllegalArgumentException(TEMPLATE_EXISTS);
                }
                deleteDirectoryRecursively(templateDir);
            }
            Files.createDirectories(templateDir);
            final Path modelFile = templateDir.resolve(safeName + CMO3_SUFFIX);
            final Method saveModel = ctx.handles().saveModelMethod(ctx.source().getClass());
            saveModelFile(saveModel, ctx.source(), modelFile);
            final boolean hasThumbnail =
                    writeRenderedThumbnail(ctx.handles(), ctx.source(), templateDir.resolve(THUMBNAIL_FILE));
            writeMetadataJson(
                    templateDir.resolve(safeName + JSON_SUFFIX),
                    safeName,
                    safeName + CMO3_SUFFIX,
                    hasThumbnail ? THUMBNAIL_FILE : "",
                    request.description(),
                    request.author());
            final ModelTemplateService.TemplateEntry entry = new ModelTemplateService.TemplateEntry(
                    canonicalId,
                    safeName,
                    ModelTemplateService.Scope.LOCAL,
                    request.author(),
                    request.description(),
                    hasThumbnail,
                    0);
            succeeded = true;
            lifecycleEvents.on(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
            return entry;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        } finally {
            lifecycleEvents.after(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId, succeeded);
        }
    }

    /**
     * Target specification for synchronous, dialog-free template export via {@link #exportTemplate}.
     *
     * @param modelFile authorized target {@code .cmo3} file path
     * @param bundleScoped when {@code true}, also writes companion {@code thumbnail.png} (when
     *     rendering is available) and metadata {@code .json} into the authorized bundle directory
     * @param templateName display name written into the bundle metadata JSON; required when {@code bundleScoped}
     * @param thumbnailFile authorized target path for {@code thumbnail.png} when {@code bundleScoped}
     * @param metadataFile authorized target path for {@code <name>.json} when {@code bundleScoped}
     */
    public record ExportTarget(
            Path modelFile, boolean bundleScoped, String templateName, Path thumbnailFile, Path metadataFile) {

        /**
         * Validates the target paths and bundle metadata fields.
         *
         * @param modelFile authorized target {@code .cmo3} file path
         * @param bundleScoped whether companion bundle files should also be written
         * @param templateName display name written into the bundle metadata JSON
         * @param thumbnailFile authorized target path for {@code thumbnail.png} when {@code bundleScoped}
         * @param metadataFile authorized target path for {@code <name>.json} when {@code bundleScoped}
         */
        public ExportTarget {
            Objects.requireNonNull(modelFile, "modelFile");
            if (bundleScoped) {
                if (templateName == null || templateName.isBlank()) {
                    throw new IllegalArgumentException(INVALID_NAME);
                }
                Objects.requireNonNull(thumbnailFile, "thumbnailFile");
                Objects.requireNonNull(metadataFile, "metadataFile");
            }
        }

        /**
         * Creates a single-file {@code .cmo3} export target without companion bundle artifacts.
         *
         * @param modelFile authorized target {@code .cmo3} file path
         * @return single-file export target
         */
        public static ExportTarget singleFile(final Path modelFile) {
            return new ExportTarget(modelFile, false, "", null, null);
        }

        /**
         * Creates a bundle-scoped export target writing {@code .cmo3}, optional {@code thumbnail.png}, and metadata JSON.
         *
         * @param modelFile authorized target {@code .cmo3} file path
         * @param templateName display name written into the bundle metadata JSON
         * @param thumbnailFile authorized target path for {@code thumbnail.png}
         * @param metadataFile authorized target path for {@code <name>.json}
         * @return bundle-scoped export target
         */
        public static ExportTarget bundle(
                final Path modelFile, final String templateName, final Path thumbnailFile, final Path metadataFile) {
            return new ExportTarget(modelFile, true, templateName, thumbnailFile, metadataFile);
        }
    }

    /**
     * Synchronously exports the active modeling document to an externally authorized {@code .cmo3}
     * file (single-file mode) or template bundle directory (bundle mode) without opening modal
     * dialogs, creating unauthorized parent directories, or spawning polling threads.
     *
     * @param target authorized export destination
     * @throws UnsupportedOperationException when the native template export service is unavailable
     * @throws IllegalStateException when off-EDT, no modeling document is active, or an Undo edit is active
     * @throws UncheckedIOException when {@code CModelSource.saveModel} returns {@code false},
     *     throws, or fails to produce non-empty output artifacts
     */
    public void exportTemplate(final ExportTarget target) {
        requireUi();
        Objects.requireNonNull(target, "target");
        authoringCoordinator.requireNoAmbientTransaction(EXPORT_REFUSAL_LABEL);
        final ExportHostContext ctx;
        try {
            ctx = exportHostContext();
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
        final boolean editing;
        try {
            editing = Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
        if (editing) {
            throw new IllegalStateException(BUSY);
        }
        Path stagedModel = null;
        Path stagedThumbnail = null;
        Path stagedMetadata = null;
        try {
            stagedModel = createStagedSiblingFile(target.modelFile(), CMO3_SUFFIX);
            saveModelFile(ctx.saveModelMethod(), ctx.source(), stagedModel);
            if (target.bundleScoped()) {
                stagedThumbnail = createStagedSiblingFile(target.thumbnailFile(), PNG_SUFFIX);
                final boolean hasThumbnail = writeRenderedThumbnail(ctx.handles(), ctx.source(), stagedThumbnail);
                final Path fileName = target.modelFile().getFileName();
                final String baseModelFileName =
                        fileName == null ? target.templateName() + CMO3_SUFFIX : fileName.toString();
                stagedMetadata = createStagedSiblingFile(target.metadataFile(), JSON_SUFFIX);
                writeMetadataJson(
                        stagedMetadata,
                        target.templateName(),
                        baseModelFileName,
                        hasThumbnail ? THUMBNAIL_FILE : "",
                        "",
                        "");
                if (!Files.isRegularFile(stagedMetadata) || Files.size(stagedMetadata) <= 0L) {
                    throw new IOException("Model template metadata JSON was not written");
                }
                moveAtomicallyWithFallback(stagedModel, target.modelFile());
                stagedModel = null;
                if (hasThumbnail) {
                    moveAtomicallyWithFallback(stagedThumbnail, target.thumbnailFile());
                    stagedThumbnail = null;
                } else {
                    Files.deleteIfExists(target.thumbnailFile());
                }
                moveAtomicallyWithFallback(stagedMetadata, target.metadataFile());
                stagedMetadata = null;
            } else {
                moveAtomicallyWithFallback(stagedModel, target.modelFile());
                stagedModel = null;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(HOST_FAILURE, failure);
        } finally {
            deleteQuietly(stagedModel);
            deleteQuietly(stagedThumbnail);
            deleteQuietly(stagedMetadata);
        }
    }

    private static Path createStagedSiblingFile(final Path target, final String suffix) throws IOException {
        final Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new IOException("Export target has no parent directory: " + target);
        }
        return TempFiles.createPathIn(parent, TEMP_EXPORT_PREFIX, suffix);
    }

    private static void moveAtomicallyWithFallback(final Path source, final Path target) throws IOException {
        DurableFile.at(target)
                .withOptions(WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED))
                .adopt(source);
    }

    private static void deleteQuietly(final Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Temp file cleanup is best-effort.
            }
        }
    }

    private static void saveModelFile(final Method saveModel, final Object source, final Path modelFile)
            throws IOException {
        final Object saved;
        try {
            saved = invoke(saveModel, source, modelFile.toFile(), false);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(HOST_FAILURE, cause != null ? cause : failure);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IOException(HOST_FAILURE, failure);
        }
        if (Boolean.FALSE.equals(saved)) {
            throw new IOException("CModelSource.saveModel returned false");
        }
        if ((saveModel.getReturnType() == boolean.class || saveModel.getReturnType() == Boolean.class)
                && !Boolean.TRUE.equals(saved)) {
            throw new IOException("CModelSource.saveModel did not return true");
        }
        if (!Files.isRegularFile(modelFile) || Files.size(modelFile) <= 0L) {
            throw new IOException("Model template save did not produce a non-empty .cmo3 file");
        }
    }

    /** Validates and imports a {@code .cmo3} payload into Cubism's local template library. */
    @Override
    public ModelTemplateService.TemplateEntry importTemplate(final ModelTemplateService.ImportRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        final String safeName = validateTemplateName(request.name());
        final byte[] cmo3Bytes = request.cmo3Bytes();
        if (cmo3Bytes.length == 0 || cmo3Bytes.length > MAX_IMPORT_BYTES) {
            throw new IllegalArgumentException(INVALID_CMO3);
        }
        final String canonicalId = LOCAL_PREFIX + safeName;
        final Optional<String> vetoReason =
                lifecycleEvents.veto(ModelTemplateLifecycleEvent.Operation.IMPORT, canonicalId);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Model template import was vetoed: " + vetoReason.orElseThrow());
        }
        lifecycleEvents.before(ModelTemplateLifecycleEvent.Operation.IMPORT, canonicalId);
        boolean succeeded = false;
        Path tempFile = null;
        try {
            final NativeModelTemplateResolver.ResolvedTemplateApi api =
                    NativeModelTemplateResolver.resolve(this.hostLoader, this.cubismVersion);
            tempFile = TempFiles.createPath(TEMP_IMPORT_PREFIX, CMO3_SUFFIX);
            Files.write(tempFile, cmo3Bytes);
            final Object loadedTemplate =
                    invoke(api.templateModelFactory(), api.templateModelCompanion(), tempFile.toFile());
            final Object loadedSource = invoke(api.templateModelSourceGetter(), loadedTemplate);
            if (loadedSource == null) {
                throw new IllegalArgumentException(INVALID_CMO3);
            }
            final Path localRoot = ensureDirectory(toPath(
                    invoke(api.directories().localDirMethod(), api.directories().singleton())));
            final Path templateDir = resolveChildDirectory(localRoot, safeName);
            if (Files.exists(templateDir)) {
                if (!request.overwrite()) {
                    throw new IllegalArgumentException(TEMPLATE_EXISTS);
                }
                deleteDirectoryRecursively(templateDir);
            }
            Files.createDirectories(templateDir);
            final Path targetModelFile = templateDir.resolve(safeName + CMO3_SUFFIX);
            Files.copy(tempFile, targetModelFile, StandardCopyOption.REPLACE_EXISTING);
            final byte[] providedThumb = request.thumbnailPngBytes();
            final boolean hasThumbnail;
            if (providedThumb != null && providedThumb.length > 0) {
                Files.write(templateDir.resolve(THUMBNAIL_FILE), providedThumb);
                hasThumbnail = true;
            } else {
                hasThumbnail = writeRenderedThumbnail(handles(), loadedSource, templateDir.resolve(THUMBNAIL_FILE));
            }
            writeMetadataJson(
                    templateDir.resolve(safeName + JSON_SUFFIX),
                    safeName,
                    safeName + CMO3_SUFFIX,
                    hasThumbnail ? THUMBNAIL_FILE : "",
                    request.description(),
                    request.author());
            succeeded = true;
            lifecycleEvents.on(ModelTemplateLifecycleEvent.Operation.IMPORT, canonicalId);
            return new ModelTemplateService.TemplateEntry(
                    canonicalId,
                    safeName,
                    ModelTemplateService.Scope.LOCAL,
                    request.author(),
                    request.description(),
                    hasThumbnail,
                    0);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        } finally {
            try {
                if (tempFile != null) {
                    try {
                        Files.deleteIfExists(tempFile);
                    } catch (IOException ignored) {
                        // Temp file cleanup is best-effort.
                    }
                }
            } finally {
                lifecycleEvents.after(ModelTemplateLifecycleEvent.Operation.IMPORT, canonicalId, succeeded);
            }
        }
    }

    /** Deletes a local template directory; rejects official templates and unsafe identifiers. */
    @Override
    public boolean delete(final String templateId) {
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        if (templateId.startsWith(OFFICIAL_PREFIX)) {
            throw new IllegalArgumentException(OFFICIAL_READONLY);
        }
        final String rawName =
                templateId.startsWith(LOCAL_PREFIX) ? templateId.substring(LOCAL_PREFIX.length()) : templateId;
        final String safeName = validateTemplateName(rawName);
        final String canonicalId = LOCAL_PREFIX + safeName;
        final Optional<String> vetoReason =
                lifecycleEvents.veto(ModelTemplateLifecycleEvent.Operation.DELETE, canonicalId);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Model template deletion was vetoed: " + vetoReason.orElseThrow());
        }
        lifecycleEvents.before(ModelTemplateLifecycleEvent.Operation.DELETE, canonicalId);
        boolean succeeded = false;
        try {
            final NativeModelTemplateResolver.ResolvedDirectories dirs =
                    NativeModelTemplateResolver.resolveDirectories(this.hostLoader, this.cubismVersion);
            final Path localRoot = toPath(invoke(dirs.localDirMethod(), dirs.singleton()));
            if (localRoot == null || !Files.isDirectory(localRoot)) {
                return false;
            }
            final boolean deleted = deleteLocalTemplate(localRoot, safeName);
            succeeded = deleted;
            if (deleted) {
                lifecycleEvents.on(ModelTemplateLifecycleEvent.Operation.DELETE, canonicalId);
            }
            return deleted;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        } finally {
            lifecycleEvents.after(ModelTemplateLifecycleEvent.Operation.DELETE, canonicalId, succeeded);
        }
    }

    /** Loads a template and computes native ArtMesh auto-pairings without mutating the active model. */
    @Override
    public ModelTemplateService.TemplatePreview preview(final ModelTemplateService.PreviewRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        try {
            final HostContext ctx = hostContext();
            final ResolvedTemplateFile templateFile =
                    resolveTemplateFile(ctx.api().directories(), request.templateId());
            final TemplateSessionHandle session =
                    openSession(ctx, templateFile.modelFile(), request.targetArtMeshIds());
            final List<ModelTemplateService.ArtMeshMapping> autoMappings = readMappings(session);
            return new ModelTemplateService.TemplatePreview(
                    true,
                    templateFile.canonicalId(),
                    ids(list(session.templateSource(), ALL_MESHES)),
                    ids(session.selectedTargetMeshes()),
                    autoMappings,
                    ids(list(session.templateSource(), ALL_DEFORMERS)),
                    ids(list(session.templateSource(), ALL_PARAMETERS)));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    /** Applies a model template to the active modeling document through the session authoring writer. */
    @Override
    public ModelTemplateService.ApplyResult apply(final ModelTemplateService.ApplyRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        final ParsedTemplateId parsedId = parseTemplateId(request.templateId());
        final String canonicalId = parsedId.canonicalId();
        final var op = ModelTemplateLifecycleEvent.Operation.APPLY;
        lifecycleEvents.veto(op, canonicalId).ifPresent(reason -> {
            throw new IllegalStateException("Model template apply was vetoed: " + reason);
        });
        lifecycleEvents.before(op, canonicalId);
        boolean succeeded = false;
        try {
            final HostContext ctx = hostContext();
            final ResolvedTemplateFile templateFile =
                    resolveTemplateFile(ctx.api().directories(), parsedId);
            final ModelTemplateService.ApplyResult result = applyResolvedFile(
                    ctx,
                    canonicalId,
                    templateFile.modelFile(),
                    request.targetArtMeshIds(),
                    request.artMeshMappings(),
                    request.replaceAutoMappings(),
                    request.idMergeMode(),
                    request.mergeOptions());
            succeeded = true;
            lifecycleEvents.on(ModelTemplateLifecycleEvent.Operation.APPLY, canonicalId);
            return result;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } finally {
            lifecycleEvents.after(ModelTemplateLifecycleEvent.Operation.APPLY, canonicalId, succeeded);
        }
    }

    /**
     * Applies a {@code .cmo3} template file directly to the active modeling document without dialogs.
     *
     * @param templateModelFile the {@code .cmo3} template file to merge into the active modeling document
     * @return the template application result summarizing merged items and mapping counts
     */
    public ModelTemplateService.ApplyResult applyFile(final File templateModelFile) {
        requireUi();
        Objects.requireNonNull(templateModelFile, "templateModelFile");
        if (!templateModelFile.isFile()) throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        final String fileName = templateModelFile.getName();
        final var op = ModelTemplateLifecycleEvent.Operation.APPLY_FILE;
        lifecycleEvents.veto(op, fileName).ifPresent(reason -> {
            throw new LifecycleOperationVetoedException("Model template file apply", reason);
        });
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    lifecycleEvents.before(op, fileName);
                    boolean succeeded = false;
                    try {
                        final ModelTemplateService.ApplyResult result;
                        if (NativeModelTemplateResolver.usesLegacyEngine(this.cubismVersion)) {
                            result = applyFileLegacy(fileName, templateModelFile);
                        } else {
                            result = applyFileModernOrLegacyFallback(fileName, templateModelFile);
                        }
                        succeeded = true;
                        lifecycleEvents.on(op, fileName);
                        return result;
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new UnsupportedOperationException(UNAVAILABLE, failure);
                    } finally {
                        lifecycleEvents.after(op, fileName, succeeded);
                    }
                },
                Objects::nonNull);
    }

    private ModelTemplateService.ApplyResult applyFileModernOrLegacyFallback(
            final String fileName, final File templateModelFile) throws ReflectiveOperationException {
        try {
            return applyResolvedFile(
                    hostContext(),
                    fileName,
                    templateModelFile,
                    List.of(),
                    List.of(),
                    false,
                    ModelTemplateService.IdMergeMode.OVERWRITE,
                    ModelTemplateService.MergeOptions.defaults());
        } catch (ClassNotFoundException missingModernHost) {
            if (this.cubismVersion != null && !this.cubismVersion.isBlank()) {
                throw missingModernHost;
            }
            return applyFileLegacy(fileName, templateModelFile);
        }
    }

    private ModelTemplateService.ApplyResult applyFileLegacy(final String fileName, final File templateModelFile)
            throws ReflectiveOperationException {
        final LegacyHostContext ctx = legacyHostContext();
        if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING))) {
            throw new IllegalStateException(BUSY);
        }
        ensureModelImageTextureMode(ctx.source());

        final NativeModelTemplateResolver.ResolvedLegacyTemplateApi api = ctx.api();
        final Object dstModel =
                HostHandleBinder.newInstance(api.modelCtor(), ctx.source(), null, LEGACY_DST_LABEL, LEGACY_DST_SIZE);
        final Object srcModel = invoke(
                api.modelLoadMethod(), api.modelCompanion(), templateModelFile, LEGACY_SRC_LABEL, LEGACY_SRC_SIZE);
        final Object templateSource = invoke(api.modelSourceGetter(), srcModel);
        final Object completePack = call(ctx.app(), COMPLETE_PACK);
        final Object session = HostHandleBinder.newInstance(api.sessionCtor(), completePack, ctx.document());
        invoke(api.sessionSetDst(), session, dstModel);
        invoke(api.sessionSetSrc(), session, srcModel);
        invoke(api.sessionSetFile(), session, templateModelFile);
        invoke(api.sessionInitPairing(), session);

        final List<ModelTemplateService.ArtMeshMapping> appliedMappings =
                readLegacyMappings(api, session, templateSource, ctx.source());

        final Set<String> deformersBefore = new LinkedHashSet<>(ids(list(ctx.source(), ALL_DEFORMERS)));
        final Set<String> parametersBefore = new LinkedHashSet<>(ids(list(ctx.source(), ALL_PARAMETERS)));

        final AtomicReference<Object> editRef = new AtomicReference<>();
        final AtomicReference<List<String>> deformersAfterRef = new AtomicReference<>();
        final AtomicReference<List<String>> parametersAfterRef = new AtomicReference<>();
        final AtomicReference<List<String>> addedDeformersRef = new AtomicReference<>(List.of());
        final AtomicReference<List<String>> addedParametersRef = new AtomicReference<>(List.of());

        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL)
                .subject("template:" + fileName)
                .refusalLabel(REFUSAL_LABEL)
                .admit((edit, transactionLabel) -> {
                    if (edit == null) {
                        throw new IllegalStateException("Editor authoring edit group is unavailable.");
                    }
                    editRef.set(edit);
                })
                .mutate(() -> {
                    try {
                        invoke(api.applyEngineMethod(), api.applyEngineSingleton(), session);
                        final Object templateUndo = invoke(api.sessionUndoGroup(), session);
                        if (templateUndo != null) {
                            invoke(api.groupUndoPlusAssign(), editRef.get(), templateUndo);
                        }
                        final List<String> deformersAfter = ids(list(ctx.source(), ALL_DEFORMERS));
                        final List<String> parametersAfter = ids(list(ctx.source(), ALL_PARAMETERS));
                        deformersAfterRef.set(deformersAfter);
                        parametersAfterRef.set(parametersAfter);
                        addedDeformersRef.set(deformersAfter.stream()
                                .filter(id -> !deformersBefore.contains(id))
                                .toList());
                        addedParametersRef.set(parametersAfter.stream()
                                .filter(id -> !parametersBefore.contains(id))
                                .toList());
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .verifyApplied(() -> postconditionSatisfied(
                        deformersBefore, parametersBefore, deformersAfterRef.get(), parametersAfterRef.get()))
                .restored(() -> templateChangesRestored(ctx.source(), addedDeformersRef.get(), addedParametersRef.get())
                        && authoringCoordinator.ambientGroupUndoApplied())
                .refresh(TEMPLATE_APPLY_REFRESH)
                .build());

        final List<String> deformersAfter = deformersAfterRef.get();
        final List<String> parametersAfter = parametersAfterRef.get();
        return new ModelTemplateService.ApplyResult(
                fileName,
                ModelTemplateService.IdMergeMode.OVERWRITE,
                appliedMappings,
                addedDeformersRef.get(),
                addedParametersRef.get(),
                deformersAfter == null ? 0 : deformersAfter.size(),
                parametersAfter == null ? 0 : parametersAfter.size());
    }

    private static List<ModelTemplateService.ArtMeshMapping> readLegacyMappings(
            final NativeModelTemplateResolver.ResolvedLegacyTemplateApi api,
            final Object session,
            final Object templateSource,
            final Object targetSource)
            throws ReflectiveOperationException {
        final Map<Object, String> templateIdsByGuid = idByGuid(list(templateSource, ALL_MESHES));
        final Map<Object, String> targetIdsByGuid = idByGuid(list(targetSource, ALL_MESHES));
        final Map<?, ?> raw = (Map<?, ?>) invoke(api.sessionPairMap(), session);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        final ArrayList<ModelTemplateService.ArtMeshMapping> result = new ArrayList<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            final String targetId = targetIdsByGuid.get(entry.getKey());
            final String templateId = templateIdsByGuid.get(entry.getValue());
            if (targetId != null && templateId != null) {
                result.add(new ModelTemplateService.ArtMeshMapping(templateId, targetId));
            }
        }
        return List.copyOf(result);
    }

    private ModelTemplateService.ApplyResult applyResolvedFile(
            final HostContext ctx,
            final String canonicalId,
            final File modelFile,
            final List<String> targetArtMeshIds,
            final List<ModelTemplateService.ArtMeshMapping> artMeshMappings,
            final boolean replaceAutoMappings,
            final ModelTemplateService.IdMergeMode idMergeMode,
            final ModelTemplateService.MergeOptions mergeOptions)
            throws ReflectiveOperationException {
        if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING))) {
            throw new IllegalStateException(BUSY);
        }
        ensureModelImageTextureMode(ctx.source());
        final TemplateSessionHandle session = openSession(ctx, modelFile, targetArtMeshIds);
        applyExplicitMappings(session, artMeshMappings, replaceAutoMappings);
        final List<ModelTemplateService.ArtMeshMapping> appliedMappings = readMappings(session);

        runApplyEngine(ctx.handles(), ctx.api(), session.session());

        final Set<String> deformersBefore = new LinkedHashSet<>(ids(list(ctx.source(), ALL_DEFORMERS)));
        final Set<String> parametersBefore = new LinkedHashSet<>(ids(list(ctx.source(), ALL_PARAMETERS)));

        final Object mergeConfig =
                NativeModelTemplateResolver.buildMergeConfig(ctx.api(), idMergeMode.name(), mergeOptions);
        final List<?> pairedTargetGuids = (List<?>) invoke(ctx.api().pairGetTargets(), session.pairManager());

        final AtomicReference<Object> editRef = new AtomicReference<>();
        final AtomicReference<List<String>> deformersAfterRef = new AtomicReference<>();
        final AtomicReference<List<String>> parametersAfterRef = new AtomicReference<>();
        final AtomicReference<List<String>> addedDeformersRef = new AtomicReference<>(List.of());
        final AtomicReference<List<String>> addedParametersRef = new AtomicReference<>(List.of());

        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL)
                .subject("template:" + canonicalId)
                .refusalLabel(REFUSAL_LABEL)
                .admit((edit, transactionLabel) -> {
                    if (edit == null) {
                        throw new IllegalStateException("Editor authoring edit group is unavailable.");
                    }
                    editRef.set(edit);
                })
                .mutate(() -> {
                    try {
                        final Object merged = invoke(
                                ctx.api().mergeWrapperApply(),
                                session.mergeWrapper(),
                                editRef.get(),
                                pairedTargetGuids,
                                mergeConfig);
                        final Object refreshedSource = merged == null ? ctx.source() : merged;
                        final List<String> deformersAfter = ids(list(refreshedSource, ALL_DEFORMERS));
                        final List<String> parametersAfter = ids(list(refreshedSource, ALL_PARAMETERS));
                        deformersAfterRef.set(deformersAfter);
                        parametersAfterRef.set(parametersAfter);
                        addedDeformersRef.set(deformersAfter.stream()
                                .filter(id -> !deformersBefore.contains(id))
                                .toList());
                        addedParametersRef.set(parametersAfter.stream()
                                .filter(id -> !parametersBefore.contains(id))
                                .toList());
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .verifyApplied(() -> postconditionSatisfied(
                        deformersBefore, parametersBefore, deformersAfterRef.get(), parametersAfterRef.get()))
                .restored(() -> templateChangesRestored(ctx.source(), addedDeformersRef.get(), addedParametersRef.get())
                        && authoringCoordinator.ambientGroupUndoApplied())
                .refresh(TEMPLATE_APPLY_REFRESH)
                .build());

        final List<String> deformersAfter = deformersAfterRef.get();
        final List<String> parametersAfter = parametersAfterRef.get();
        return new ModelTemplateService.ApplyResult(
                canonicalId,
                idMergeMode,
                appliedMappings,
                addedDeformersRef.get(),
                addedParametersRef.get(),
                deformersAfter == null ? 0 : deformersAfter.size(),
                parametersAfter == null ? 0 : parametersAfter.size());
    }

    private static boolean postconditionSatisfied(
            final Set<String> deformersBefore,
            final Set<String> parametersBefore,
            final List<String> deformersAfter,
            final List<String> parametersAfter) {
        return deformersAfter != null
                && parametersAfter != null
                && deformersAfter.size() >= deformersBefore.size()
                && parametersAfter.size() >= parametersBefore.size();
    }

    private static boolean templateChangesRestored(
            final Object source, final List<String> addedDeformers, final List<String> addedParameters) {
        try {
            if (addedDeformers != null && !addedDeformers.isEmpty()) {
                final Set<String> currentDeformers = new HashSet<>(ids(list(source, ALL_DEFORMERS)));
                for (String deformerId : addedDeformers) {
                    if (currentDeformers.contains(deformerId)) {
                        return false;
                    }
                }
            }
            if (addedParameters != null && !addedParameters.isEmpty()) {
                final Set<String> currentParameters = new HashSet<>(ids(list(source, ALL_PARAMETERS)));
                for (String parameterId : addedParameters) {
                    if (currentParameters.contains(parameterId)) {
                        return false;
                    }
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }
    /** Scans local and official template roots into detached metadata entries. */
    static List<ModelTemplateService.TemplateEntry> scanLibraries(final Path localRoot, final Path officialRoot) {
        final ArrayList<ModelTemplateService.TemplateEntry> entries = new ArrayList<>();
        scanScope(localRoot, ModelTemplateService.Scope.LOCAL, entries);
        scanScope(officialRoot, ModelTemplateService.Scope.OFFICIAL, entries);
        entries.sort(Comparator.comparing(ModelTemplateService.TemplateEntry::scope)
                .thenComparing(ModelTemplateService.TemplateEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    /** Deletes a validated local template folder under {@code localRoot}. */
    static boolean deleteLocalTemplate(final Path localRoot, final String safeName) throws IOException {
        final Path dir = resolveChildDirectory(localRoot, safeName);
        if (!Files.exists(dir)) {
            return false;
        }
        deleteDirectoryRecursively(dir);
        return true;
    }

    /** Validates that a template name is safe for use as a single subdirectory and filename stem. */
    static String validateTemplateName(final String name) {
        if (name == null) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        final String trimmed = name.trim();
        if (trimmed.isEmpty()
                || trimmed.length() > MAX_NAME_LENGTH
                || ".".equals(trimmed)
                || "..".equals(trimmed)
                || trimmed.contains("..")
                || INVALID_NAME_CHARS.matcher(trimmed).find()) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        return trimmed;
    }

    /** Writes Cubism's {@code chooser.a} compatible template metadata JSON file. */
    static void writeMetadataJson(
            final Path target,
            final String name,
            final String baseModelFileName,
            final String thumbnailFileName,
            final String description,
            final String author)
            throws IOException {
        final LinkedHashMap<String, Object> doc = new LinkedHashMap<>();
        doc.put(KEY_FORMAT_VERSION, 0);
        doc.put(KEY_MODEL_VERSION, 0);
        doc.put(KEY_NAME, name);
        doc.put(KEY_BASE_MODEL, baseModelFileName);
        doc.put(KEY_THUMBNAIL, thumbnailFileName == null ? "" : thumbnailFileName);
        doc.put(KEY_DESCRIPTION, description == null ? "" : description);
        doc.put(KEY_AUTHOR, author == null ? "" : author);
        doc.put(KEY_ATTACHMENTS, List.of());
        Files.writeString(target, Json.stringify(doc), StandardCharsets.UTF_8);
    }

    private static void scanScope(
            final Path root,
            final ModelTemplateService.Scope scope,
            final List<ModelTemplateService.TemplateEntry> out) {
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        final String prefix = scope == ModelTemplateService.Scope.LOCAL ? LOCAL_PREFIX : OFFICIAL_PREFIX;
        try (Stream<Path> children = Files.list(root)) {
            for (Path child : children.filter(Files::isDirectory).toList()) {
                final DiscoveredTemplate discovered = inspectTemplateDirectory(child);
                if (discovered == null) {
                    continue;
                }
                final String dirName = child.getFileName().toString();
                out.add(new ModelTemplateService.TemplateEntry(
                        prefix + dirName,
                        discovered.name(),
                        scope,
                        discovered.author(),
                        discovered.description(),
                        discovered.hasThumbnail(),
                        discovered.attachmentCount()));
            }
        } catch (IOException ignored) {
            // Unreadable template directory degrades to empty scope list.
        }
    }

    private static DiscoveredTemplate inspectTemplateDirectory(final Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            final List<Path> regularFiles = files.filter(Files::isRegularFile).toList();
            for (Path file : regularFiles) {
                final String fileName = file.getFileName().toString();
                if (!fileName.toLowerCase().endsWith(JSON_SUFFIX)) {
                    continue;
                }
                final Map<String, ?> parsed = parseJsonObject(file);
                if (parsed == null) {
                    continue;
                }
                final String baseModel = stringField(parsed, KEY_BASE_MODEL);
                if (baseModel.isBlank()) {
                    continue;
                }
                final Path modelPath = dir.resolve(baseModel).normalize();
                if (!modelPath.startsWith(dir) || !Files.isRegularFile(modelPath)) {
                    continue;
                }
                final String displayName = stringField(parsed, KEY_NAME);
                final String thumb = stringField(parsed, KEY_THUMBNAIL);
                final boolean hasThumb = !thumb.isBlank()
                        && dir.resolve(thumb).normalize().startsWith(dir)
                        && Files.isRegularFile(dir.resolve(thumb).normalize());
                final Object attachments = parsed.get(KEY_ATTACHMENTS);
                final int attachmentCount = attachments instanceof List<?> list ? list.size() : 0;
                return new DiscoveredTemplate(
                        displayName.isBlank() ? dir.getFileName().toString() : displayName,
                        stringField(parsed, KEY_AUTHOR),
                        stringField(parsed, KEY_DESCRIPTION),
                        modelPath,
                        hasThumb,
                        attachmentCount);
            }
            for (Path file : regularFiles) {
                if (file.getFileName().toString().toLowerCase().endsWith(CMO3_SUFFIX)) {
                    final String dirName = dir.getFileName().toString();
                    return new DiscoveredTemplate(
                            dirName, "", "", file, Files.isRegularFile(dir.resolve(THUMBNAIL_FILE)), 0);
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private static Map<String, ?> parseJsonObject(final Path file) {
        try {
            return Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static String stringField(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        return value instanceof String text ? text : "";
    }

    private record ParsedTemplateId(ModelTemplateService.Scope scope, String dirName, String canonicalId) {}

    private static ParsedTemplateId parseTemplateId(final String templateId) {
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final ModelTemplateService.Scope scope;
        final String dirName;
        if (templateId.startsWith(OFFICIAL_PREFIX)) {
            scope = ModelTemplateService.Scope.OFFICIAL;
            dirName = validateTemplateName(templateId.substring(OFFICIAL_PREFIX.length()));
        } else if (templateId.startsWith(LOCAL_PREFIX)) {
            scope = ModelTemplateService.Scope.LOCAL;
            dirName = validateTemplateName(templateId.substring(LOCAL_PREFIX.length()));
        } else {
            scope = ModelTemplateService.Scope.LOCAL;
            dirName = validateTemplateName(templateId);
        }
        final String canonicalId =
                (scope == ModelTemplateService.Scope.LOCAL ? LOCAL_PREFIX : OFFICIAL_PREFIX) + dirName;
        return new ParsedTemplateId(scope, dirName, canonicalId);
    }

    private static ResolvedTemplateFile resolveTemplateFile(
            final NativeModelTemplateResolver.ResolvedDirectories dirs, final String templateId)
            throws ReflectiveOperationException {
        return resolveTemplateFile(dirs, parseTemplateId(templateId));
    }

    private static ResolvedTemplateFile resolveTemplateFile(
            final NativeModelTemplateResolver.ResolvedDirectories dirs, final ParsedTemplateId parsedId)
            throws ReflectiveOperationException {
        final Path root = parsedId.scope() == ModelTemplateService.Scope.LOCAL
                ? toPath(invoke(dirs.localDirMethod(), dirs.singleton()))
                : (dirs.officialDirMethod() == null
                        ? null
                        : toPath(invoke(dirs.officialDirMethod(), dirs.singleton())));
        if (root == null || !Files.isDirectory(root)) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final Path dir = resolveChildDirectory(root, parsedId.dirName());
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        final DiscoveredTemplate discovered = inspectTemplateDirectory(dir);
        if (discovered == null) {
            throw new IllegalArgumentException(TEMPLATE_NOT_FOUND);
        }
        return new ResolvedTemplateFile(
                parsedId.canonicalId(), discovered.modelPath().toFile());
    }

    private static TemplateSessionHandle openSession(
            final HostContext ctx, final File templateCmo3File, final List<String> requestedTargetArtMeshIds)
            throws ReflectiveOperationException {
        final List<?> allTargetMeshes = list(ctx.source(), ALL_MESHES);
        final List<Object> selectedMeshes = selectTargetMeshes(allTargetMeshes, requestedTargetArtMeshIds);
        final ArrayList<Object> selectedGuids = new ArrayList<>(selectedMeshes.size());
        for (Object mesh : selectedMeshes) {
            selectedGuids.add(call(mesh, GET_GUID));
        }
        final Object mergeWrapper =
                invoke(ctx.api().mergeWrapperFactory(), ctx.api().mergeWrapperCompanion(), ctx.source(), selectedGuids);
        final Object completePack = call(ctx.app(), COMPLETE_PACK);
        final Object session =
                HostHandleBinder.newInstance(ctx.api().sessionCtor(), mergeWrapper, completePack, ctx.document());
        final Object templateModel =
                invoke(ctx.api().templateModelFactory(), ctx.api().templateModelCompanion(), templateCmo3File);
        final Object templateSource = invoke(ctx.api().templateModelSourceGetter(), templateModel);
        invoke(ctx.api().sessionSetTemplate(), session, templateModel);
        invoke(ctx.handles().setNameMethod(templateSource.getClass()), templateSource, TEMPLATE_MODEL_LABEL);
        invoke(ctx.api().sessionSetFile(), session, templateCmo3File);
        invoke(ctx.api().sessionInitPairing(), session);
        final Object pairManager = invoke(ctx.api().sessionGetPairManager(), session);
        return new TemplateSessionHandle(mergeWrapper, session, pairManager, templateSource, selectedMeshes, ctx.api());
    }

    private static void applyExplicitMappings(
            final TemplateSessionHandle session,
            final List<ModelTemplateService.ArtMeshMapping> mappings,
            final boolean replaceAutoMappings)
            throws ReflectiveOperationException {
        if (replaceAutoMappings) {
            invoke(session.api().pairClear(), session.pairManager());
        }
        if (mappings == null || mappings.isEmpty()) {
            return;
        }
        final Map<String, Object> templateGuidsById = guidById(list(session.templateSource(), ALL_MESHES));
        final Map<String, Object> targetGuidsById = guidById(session.selectedTargetMeshes());
        for (ModelTemplateService.ArtMeshMapping mapping : mappings) {
            final Object templateGuid = templateGuidsById.get(mapping.templateArtMeshId());
            final Object targetGuid = targetGuidsById.get(mapping.targetArtMeshId());
            if (templateGuid == null || targetGuid == null) {
                throw new IllegalArgumentException(INVALID_MAPPING);
            }
            invoke(session.api().pairAdd(), session.pairManager(), targetGuid, templateGuid);
        }
    }

    private static List<ModelTemplateService.ArtMeshMapping> readMappings(final TemplateSessionHandle session)
            throws ReflectiveOperationException {
        final Map<Object, String> templateIdsByGuid = idByGuid(list(session.templateSource(), ALL_MESHES));
        final Map<Object, String> targetIdsByGuid = idByGuid(session.selectedTargetMeshes());
        final Map<?, ?> raw = session.api().pairGetMap() != null
                ? (Map<?, ?>) invoke(session.api().pairGetMap(), session.pairManager())
                : (Map<?, ?>) session.api().pairMapField().get(session.pairManager());
        final ArrayList<ModelTemplateService.ArtMeshMapping> result = new ArrayList<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            final String targetId = targetIdsByGuid.get(entry.getKey());
            final String templateId = templateIdsByGuid.get(entry.getValue());
            if (targetId != null && templateId != null) {
                result.add(new ModelTemplateService.ArtMeshMapping(templateId, targetId));
            }
        }
        return List.copyOf(result);
    }

    private static void runApplyEngine(
            final LoaderHandles handles,
            final NativeModelTemplateResolver.ResolvedTemplateApi api,
            final Object session)
            throws ReflectiveOperationException {
        final Method applyMethod = api.applyEngineMethod();
        if (applyMethod.getParameterCount() == 1) {
            invoke(applyMethod, api.applyEngineSingleton(), session);
            return;
        }
        final Object noopCallback = handles.noopFunction0Callback(api);
        invoke(applyMethod, api.applyEngineSingleton(), session, noopCallback);
    }

    private static void ensureModelImageTextureMode(final Object source) throws ReflectiveOperationException {
        final Object textureManager = call(source, GET_TEXTURE_MANAGER);
        if (textureManager != null) {
            final Method method = HostHandleBinder.findMethod(textureManager.getClass(), CHANGE_TO_MODEL_IMAGE);
            if (method != null) {
                invoke(method, textureManager);
            }
        }
    }

    private static boolean writeRenderedThumbnail(
            final LoaderHandles handles, final Object modelSource, final Path targetPng) {
        try {
            final Method renderDefault = handles.renderDefaultMethod(modelSource.getClass());
            if (renderDefault == null) {
                return false;
            }
            final Object writableImage =
                    invoke(renderDefault, null, modelSource, 0, 0, null, null, null, RENDER_DEFAULT_MASK, null);
            if (writableImage == null) {
                return false;
            }
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            final Method writePng = handles.writePngMethod(writableImage.getClass());
            invoke(writePng, writableImage, buffer);
            final byte[] bytes = buffer.toByteArray();
            if (bytes.length == 0) {
                return false;
            }
            Files.write(targetPng, bytes);
            return true;
        } catch (ReflectiveOperationException | IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static List<Object> selectTargetMeshes(final List<?> allMeshes, final List<String> requestedIds)
            throws ReflectiveOperationException {
        if (requestedIds == null || requestedIds.isEmpty()) {
            return new ArrayList<>(allMeshes);
        }
        final Map<String, Object> byId = new LinkedHashMap<>();
        for (Object mesh : allMeshes) {
            byId.put(id(mesh), mesh);
        }
        final ArrayList<Object> selected = new ArrayList<>(requestedIds.size());
        for (String targetId : requestedIds) {
            final Object mesh = byId.get(targetId);
            if (mesh == null) {
                throw new IllegalArgumentException(INVALID_MAPPING);
            }
            selected.add(mesh);
        }
        return selected;
    }

    private static Map<String, Object> guidById(final List<?> drawables) throws ReflectiveOperationException {
        final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        for (Object drawable : drawables) {
            map.put(id(drawable), call(drawable, GET_GUID));
        }
        return map;
    }

    private static Map<Object, String> idByGuid(final List<?> drawables) throws ReflectiveOperationException {
        final LinkedHashMap<Object, String> map = new LinkedHashMap<>();
        for (Object drawable : drawables) {
            map.put(call(drawable, GET_GUID), id(drawable));
        }
        return map;
    }

    private ExportHostContext exportHostContext() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
        final LoaderHandles handles = handles();
        // Verify the host provides Cubism's 5.1.00+ template subsystem via JSON-backed symbol table.
        NativeModelTemplateResolver.resolveDirectories(loader, this.cubismVersion);
        final HostTypes hostTypes = handles.hostTypes();
        final Object companion = hostTypes.companionField().get(null);
        final Object app = call(companion, INSTANCE_GETTER);
        if (app == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object view = call(app, CURRENT_VIEW);
        if (view == null || !hostTypes.modelViewType().isInstance(view)) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        final Object mode = call(app, CURRENT_MODE);
        if (mode == null || !hostTypes.mainModeType().isInstance(mode)) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        final Object document = call(view, GET_DOC);
        if (document == null) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        final Object model = call(view, GET_MODEL);
        if (model == null) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        final Object source = call(model, GET_SOURCE);
        if (source == null) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        final Method saveModelMethod = handles.saveModelMethod(source.getClass());
        return new ExportHostContext(handles, mode, source, saveModelMethod);
    }

    private HostContext hostContext() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
        final LoaderHandles handles = handles();
        final NativeModelTemplateResolver.ResolvedTemplateApi api =
                NativeModelTemplateResolver.resolve(loader, this.cubismVersion);
        final HostTypes hostTypes = handles.hostTypes();
        final Object companion = hostTypes.companionField().get(null);
        final Object app = call(companion, INSTANCE_GETTER);
        if (app == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object view = call(app, CURRENT_VIEW);
        if (view == null || !hostTypes.modelViewType().isInstance(view)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object mode = call(app, CURRENT_MODE);
        if (mode == null || !hostTypes.mainModeType().isInstance(mode)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object document = call(view, GET_DOC);
        final Object model = call(view, GET_MODEL);
        final Object source = call(model, GET_SOURCE);
        return new HostContext(loader, handles, api, app, document, mode, model, source);
    }

    private LegacyHostContext legacyHostContext() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
        final LoaderHandles handles = handles();
        final NativeModelTemplateResolver.ResolvedLegacyTemplateApi api =
                NativeModelTemplateResolver.resolveLegacy(loader, this.cubismVersion);
        final HostTypes hostTypes = handles.hostTypes();
        final Object companion = hostTypes.companionField().get(null);
        final Object app = call(companion, INSTANCE_GETTER);
        if (app == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object view = call(app, CURRENT_VIEW);
        if (view == null || !hostTypes.modelViewType().isInstance(view)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object mode = call(app, CURRENT_MODE);
        if (mode == null || !hostTypes.mainModeType().isInstance(mode)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object document = call(view, GET_DOC);
        final Object model = call(view, GET_MODEL);
        final Object source = call(model, GET_SOURCE);
        return new LegacyHostContext(api, app, document, mode, source);
    }

    private LoaderHandles handles() {
        LoaderHandles handles = this.cachedHandles;
        if (handles == null) {
            handles = handlesFor(this.hostLoader);
            this.cachedHandles = handles;
        }
        return handles;
    }

    private static LoaderHandles handlesFor(final ClassLoader loader) {
        return HANDLES_CACHE.get(loader);
    }

    private static Path ensureDirectory(final Path dir) throws IOException {
        if (dir == null) {
            throw new IllegalStateException(UNAVAILABLE);
        }
        Files.createDirectories(dir);
        return dir;
    }

    private static Path resolveChildDirectory(final Path root, final String safeName) {
        final Path normalizedRoot = root.toAbsolutePath().normalize();
        final Path child = normalizedRoot.resolve(safeName).normalize();
        if (!child.startsWith(normalizedRoot) || child.equals(normalizedRoot)) {
            throw new IllegalArgumentException(INVALID_NAME);
        }
        return child;
    }

    private static void deleteDirectoryRecursively(final Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            final List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static Path toPath(final Object value) {
        return value instanceof File file ? file.toPath() : null;
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return HostClassCache.load(loader, name, false);
    }

    private static Object call(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Method method = HostHandleBinder.findMethod(receiver.getClass(), name);
        if (method == null) {
            throw new NoSuchMethodException(name);
        }
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... arguments)
            throws ReflectiveOperationException {
        try {
            return HostHandleBinder.invokeMethod(method, receiver, arguments);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure.getCause() instanceof Error error) {
                throw error;
            }
            throw failure;
        }
    }

    private static List<?> list(final Object receiver, final String name) throws ReflectiveOperationException {
        return (List<?>) call(receiver, name);
    }

    private static String id(final Object value) throws ReflectiveOperationException {
        return (String) call(call(value, GET_ID), ID_STRING);
    }

    private static List<String> ids(final List<?> values) throws ReflectiveOperationException {
        final ArrayList<String> result = new ArrayList<>(values.size());
        for (Object value : values) {
            result.add(id(value));
        }
        return List.copyOf(result);
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException(WRONG_THREAD);
        }
    }

    private record DiscoveredTemplate(
            String name,
            String author,
            String description,
            Path modelPath,
            boolean hasThumbnail,
            int attachmentCount) {}

    private record ResolvedTemplateFile(String canonicalId, File modelFile) {}

    private record HostTypes(Field companionField, Class<?> modelViewType, Class<?> mainModeType) {}

    private static final class LoaderHandles {
        private final ClassLoader loader;
        private volatile HostTypes hostTypes;
        private volatile Object noopFunction0Callback;
        private final ConcurrentMap<Class<?>, Method> saveModelMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> setNameMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Optional<Method>> renderDefaultMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> writePngMethods = new ConcurrentHashMap<>();

        LoaderHandles(final ClassLoader loader) {
            this.loader = loader;
        }

        HostTypes hostTypes() throws ReflectiveOperationException {
            HostTypes resolved = this.hostTypes;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> appType = type(loader, APP);
            final Field companionField = HostHandleBinder.publicField(appType, COMPANION);
            final Class<?> modelViewType = type(loader, MODEL_VIEW);
            final Class<?> mainModeType = type(loader, MAIN_MODE);
            resolved = new HostTypes(companionField, modelViewType, mainModeType);
            this.hostTypes = resolved;
            return resolved;
        }

        Method saveModelMethod(final Class<?> sourceType) throws NoSuchMethodException {
            final Method cached = saveModelMethods.get(sourceType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(sourceType, SAVE_MODEL, File.class, boolean.class);
            final Method existing = saveModelMethods.putIfAbsent(sourceType, resolved);
            return existing == null ? resolved : existing;
        }

        Method setNameMethod(final Class<?> sourceType) throws NoSuchMethodException {
            final Method cached = setNameMethods.get(sourceType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(sourceType, SET_NAME, String.class);
            final Method existing = setNameMethods.putIfAbsent(sourceType, resolved);
            return existing == null ? resolved : existing;
        }

        Method renderDefaultMethod(final Class<?> sourceType) {
            final Optional<Method> cached = renderDefaultMethods.get(sourceType);
            if (cached != null) {
                return cached.orElse(null);
            }
            Method found = null;
            for (Method method : sourceType.getMethods()) {
                if (RENDERED_IMAGE_DEFAULT.equals(method.getName()) && method.getParameterCount() == 8) {
                    found = method;
                    break;
                }
            }
            final Optional<Method> entry = Optional.ofNullable(found);
            final Optional<Method> existing = renderDefaultMethods.putIfAbsent(sourceType, entry);
            return (existing == null ? entry : existing).orElse(null);
        }

        Method writePngMethod(final Class<?> imageType) throws NoSuchMethodException {
            final Method cached = writePngMethods.get(imageType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(imageType, WRITE_PNG, OutputStream.class);
            final Method existing = writePngMethods.putIfAbsent(imageType, resolved);
            return existing == null ? resolved : existing;
        }

        Object noopFunction0Callback(final NativeModelTemplateResolver.ResolvedTemplateApi api)
                throws ReflectiveOperationException {
            Object cached = this.noopFunction0Callback;
            if (cached != null) {
                return cached;
            }
            final Object unit =
                    HostHandleBinder.publicField(api.unitType(), "INSTANCE").get(null);
            final Object created = Proxy.newProxyInstance(
                    api.function0Type().getClassLoader(),
                    new Class<?>[] {api.function0Type()},
                    (proxy, method, args) -> unit);
            this.noopFunction0Callback = created;
            return created;
        }
    }

    private record ExportHostContext(LoaderHandles handles, Object mode, Object source, Method saveModelMethod) {}

    private record HostContext(
            ClassLoader loader,
            LoaderHandles handles,
            NativeModelTemplateResolver.ResolvedTemplateApi api,
            Object app,
            Object document,
            Object mode,
            Object model,
            Object source) {}

    private record LegacyHostContext(
            NativeModelTemplateResolver.ResolvedLegacyTemplateApi api,
            Object app,
            Object document,
            Object mode,
            Object source) {}

    private record TemplateSessionHandle(
            Object mergeWrapper,
            Object session,
            Object pairManager,
            Object templateSource,
            List<Object> selectedTargetMeshes,
            NativeModelTemplateResolver.ResolvedTemplateApi api) {}
}
