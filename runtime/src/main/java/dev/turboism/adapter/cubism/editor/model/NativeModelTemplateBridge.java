package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.CMO3_SUFFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.INVALID_NAME;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.JSON_SUFFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.LOCAL_PREFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.OFFICIAL_PREFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.PNG_SUFFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.TEMPLATE_NOT_FOUND;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.TEMP_EXPORT_PREFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.THUMBNAIL_FILE;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.createStagedSiblingFile;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.deleteDirectoryRecursively;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.deleteQuietly;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.ensureDirectory;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.moveAtomicallyWithFallback;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.resolveChildDirectory;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.toPath;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.io.TempFiles;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.ui.host.EdtDispatch;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Session-bound bridge implementing {@link ModelTemplateService} over Cubism's native Model
 * Template library and non-interactive template application engine, routing mutating merges
 * through {@link EditorAuthoringWriter}.
 */
public final class NativeModelTemplateBridge implements ModelTemplateService, AutoCloseable {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";

    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String MODEL_VIEW = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String COMPANION = "Companion";
    static final String INSTANCE_GETTER = hostSymbol("instanceGetter");
    static final String CURRENT_VIEW = "getCurrentViewContext";
    static final String CURRENT_MODE = "getCurrentEditMode";
    static final String GET_DOC = "getDoc";
    static final String GET_MODEL = "getModel";
    static final String GET_SOURCE = "getSource";
    static final String COMPLETE_PACK = "getCompletePack";
    static final String ALL_MESHES = "getAllArtMeshes";
    static final String ALL_DEFORMERS = "getAllDeformers";
    static final String ALL_PARAMETERS = "getAllParameters";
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
    static final String IS_EDITING = "isEditing";

    private static final String TEMPLATE_MODEL_LABEL = "template model";
    static final String OPERATION_ID = "cubism.template.apply";
    static final String REFUSAL_LABEL = "ModelTemplate.apply";
    private static final String CREATE_REFUSAL_LABEL = "ModelTemplate.create";
    private static final String EXPORT_REFUSAL_LABEL = "ModelTemplate.export";
    static final String UNDO_LABEL = "Turboism Apply Template";
    private static final String TEMP_IMPORT_PREFIX = "turboism-template-import-";
    private static final int MAX_IMPORT_BYTES = 128 * 1024 * 1024;
    private static final int RENDER_DEFAULT_MASK = 31;

    static final Set<EditorRefreshRequirement> TEMPLATE_APPLY_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_SETUP_AND_VERIFY,
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.PARAMETER_STRUCTURE,
            EditorRefreshRequirement.INSPECTOR,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    static final String UNAVAILABLE = "Native Model Template service is unavailable";
    private static final String WRONG_THREAD = "Model Template operations require the Editor UI thread";
    private static final String NO_ACTIVE_MODEL = "No active modeling document is available";
    static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String TEMPLATE_EXISTS = "A local template with this name already exists";
    private static final String OFFICIAL_READONLY = "Official model templates cannot be deleted";
    private static final String INVALID_CMO3 = "The provided .cmo3 payload is empty, oversized, or invalid";
    private static final String INVALID_MAPPING = "Template ArtMesh mapping references an unknown ArtMesh ID";
    static final String HOST_FAILURE = "Native Model Template invocation failed";

    private static final ReflectCaches.PerClassLoaderCache<LoaderHandles> HANDLES_CACHE =
            ReflectCaches.perClassLoader(LoaderHandles::new);

    private final ClassLoader hostLoader;
    private final String cubismVersion;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private volatile ModelTemplateLifecycleEvents lifecycleEvents;
    private volatile LoaderHandles cachedHandles;
    private final ModelTemplatePreviewSessionCache previewCache = new ModelTemplatePreviewSessionCache();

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

    /**
     * Subscribes preview session cache invalidation to document, model object, history, and
     * model-template lifecycle {@code After} events on the given session event broker.
     *
     * @param broker session event broker, or {@code null} to detach existing subscriptions
     */
    public void bindInvalidationEventBroker(final RuntimeEventBroker broker) {
        previewCache.bindInvalidationEventBroker(broker, this);
    }

    /**
     * Immediately invalidates all cached preview sessions so subsequent preview or apply calls
     * reload fresh template state.
     */
    public void invalidatePreviewCache() {
        previewCache.invalidate();
    }

    /** Installs a test observer notified whenever {@link #invalidatePreviewCache()} runs. */
    void setInvalidationObserverForTest(final Runnable observer) {
        previewCache.setInvalidationObserverForTest(observer);
    }

    /** Returns the number of cached preview sessions (for tests). */
    int previewCacheSizeForTest() {
        return previewCache.sizeForTest();
    }

    /** Clears cached preview sessions and releases any bound lifecycle event subscriptions. */
    @Override
    public void close() {
        previewCache.close();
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
        Objects.requireNonNull(request, "request");
        final String safeName = validateTemplateName(request.name());
        final String canonicalId = LOCAL_PREFIX + safeName;
        if (SwingUtilities.isEventDispatchThread()) {
            return createOnEdt(request, safeName, canonicalId);
        }
        return createOffEdt(request, safeName, canonicalId);
    }

    private ModelTemplateService.TemplateEntry createOnEdt(
            final ModelTemplateService.CreateRequest request, final String safeName, final String canonicalId) {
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
            invalidatePreviewCache();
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

    private ModelTemplateService.TemplateEntry createOffEdt(
            final ModelTemplateService.CreateRequest request, final String safeName, final String canonicalId) {
        final AtomicBoolean beforePublished = new AtomicBoolean(false);
        boolean succeeded = false;
        Path stagedModel = null;
        try {
            final NativeModelTemplateResolver.ResolvedDirectories dirs =
                    NativeModelTemplateResolver.resolveDirectories(this.hostLoader, this.cubismVersion);
            final Path localRoot = ensureDirectory(toPath(invoke(dirs.localDirMethod(), dirs.singleton())));
            final Path templateDir = resolveChildDirectory(localRoot, safeName);
            stagedModel = TempFiles.createPathIn(localRoot, TEMP_EXPORT_PREFIX, CMO3_SUFFIX);
            final Path stagedModelPath = stagedModel;
            final CapturedCreatePayload captured = invokeOnEdt(() -> {
                authoringCoordinator.requireNoAmbientTransaction(CREATE_REFUSAL_LABEL);
                final Optional<String> vetoReason =
                        lifecycleEvents.veto(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
                if (vetoReason.isPresent()) {
                    throw new IllegalStateException("Model template creation was vetoed: " + vetoReason.orElseThrow());
                }
                lifecycleEvents.before(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
                beforePublished.set(true);
                final HostContext ctx = hostContext();
                if (Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING))) {
                    throw new IllegalStateException(BUSY);
                }
                if (Files.exists(templateDir) && !request.overwrite()) {
                    throw new IllegalArgumentException(TEMPLATE_EXISTS);
                }
                final Method saveModel =
                        ctx.handles().saveModelMethod(ctx.source().getClass());
                saveModelFile(saveModel, ctx.source(), stagedModelPath);
                final byte[] thumbnailBytes = renderThumbnailPngBytes(ctx.handles(), ctx.source());
                return new CapturedCreatePayload(thumbnailBytes);
            });

            if (Files.exists(templateDir)) {
                if (!request.overwrite()) {
                    throw new IllegalArgumentException(TEMPLATE_EXISTS);
                }
                deleteDirectoryRecursively(templateDir);
            }
            Files.createDirectories(templateDir);
            final Path modelFile = templateDir.resolve(safeName + CMO3_SUFFIX);
            moveAtomicallyWithFallback(stagedModel, modelFile);
            stagedModel = null;

            final boolean hasThumbnail =
                    captured.thumbnailPngBytes() != null && captured.thumbnailPngBytes().length > 0;
            if (hasThumbnail) {
                Files.write(templateDir.resolve(THUMBNAIL_FILE), captured.thumbnailPngBytes());
            }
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
            invalidatePreviewCache();
            succeeded = true;
            lifecycleEvents.on(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId);
            return entry;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        } finally {
            deleteQuietly(stagedModel);
            if (beforePublished.get()) {
                lifecycleEvents.after(ModelTemplateLifecycleEvent.Operation.CREATE, canonicalId, succeeded);
            }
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
            final File tempModelFile = tempFile.toFile();
            final Object loadedTemplate = loadTemplateModelWithEdtFallback(api, tempModelFile);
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
                final byte[] renderedThumb = SwingUtilities.isEventDispatchThread()
                        ? renderThumbnailPngBytes(handles(), loadedSource)
                        : invokeOnEdt(() -> renderThumbnailPngBytes(handles(), loadedSource));
                if (renderedThumb != null && renderedThumb.length > 0) {
                    Files.write(templateDir.resolve(THUMBNAIL_FILE), renderedThumb);
                    hasThumbnail = true;
                } else {
                    hasThumbnail = false;
                }
            }
            writeMetadataJson(
                    templateDir.resolve(safeName + JSON_SUFFIX),
                    safeName,
                    safeName + CMO3_SUFFIX,
                    hasThumbnail ? THUMBNAIL_FILE : "",
                    request.description(),
                    request.author());
            invalidatePreviewCache();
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
                deleteQuietly(tempFile);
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
                invalidatePreviewCache();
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
        Objects.requireNonNull(request, "request");
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                final HostContext ctx = hostContext();
                final ModelTemplateFileSupport.ResolvedTemplateFile templateFile =
                        ModelTemplateFileSupport.resolveTemplateFile(ctx.api().directories(), request.templateId());
                return previewOnEdt(ctx, templateFile, request.targetArtMeshIds(), null);
            }
            final NativeModelTemplateResolver.ResolvedTemplateApi api =
                    NativeModelTemplateResolver.resolve(this.hostLoader, this.cubismVersion);
            final ModelTemplateFileSupport.ResolvedTemplateFile templateFile =
                    ModelTemplateFileSupport.resolveTemplateFile(api.directories(), request.templateId());
            final ModelTemplatePreviewSessionCache.FileStamp fileStamp =
                    ModelTemplatePreviewSessionCache.FileStamp.of(templateFile.modelFile());
            final boolean hasCandidateCacheEntry =
                    previewCache.hasCandidate(templateFile.canonicalId(), fileStamp, request.targetArtMeshIds());
            final Object preloadedTemplateModel =
                    hasCandidateCacheEntry ? null : tryPreloadTemplateModelOffEdt(api, templateFile.modelFile());
            return invokeOnEdt(() -> {
                final HostContext ctx = hostContext();
                return previewOnEdt(ctx, templateFile, request.targetArtMeshIds(), preloadedTemplateModel);
            });
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    private ModelTemplateService.TemplatePreview previewOnEdt(
            final HostContext ctx,
            final ModelTemplateFileSupport.ResolvedTemplateFile templateFile,
            final List<String> requestedTargetArtMeshIds,
            final Object preloadedTemplateModel)
            throws ReflectiveOperationException {
        final List<String> currentAllTargetMeshIds = ids(list(ctx.source(), ALL_MESHES));
        final ModelTemplatePreviewSessionCache.PreviewSessionCacheKey cacheKey = previewCache.buildKey(
                templateFile.canonicalId(),
                templateFile.modelFile(),
                ctx.document(),
                ctx.source(),
                requestedTargetArtMeshIds);
        final ModelTemplatePreviewSessionCache.CachedPreviewSession cached =
                previewCache.lookup(cacheKey, ctx.document(), ctx.source(), currentAllTargetMeshIds, false);
        if (cached != null) {
            return cached.preview();
        }
        final long epochAtOpen = previewCache.currentEpoch();
        final TemplateSessionHandle session = openSessionWithOptionalPreloadedTemplate(
                ctx, templateFile.modelFile(), requestedTargetArtMeshIds, preloadedTemplateModel);
        final List<ModelTemplateService.ArtMeshMapping> autoMappings = readMappings(session);
        final ModelTemplateService.TemplatePreview preview = new ModelTemplateService.TemplatePreview(
                true,
                templateFile.canonicalId(),
                ids(list(session.templateSource(), ALL_MESHES)),
                ids(session.selectedTargetMeshes()),
                autoMappings,
                ids(list(session.templateSource(), ALL_DEFORMERS)),
                ids(list(session.templateSource(), ALL_PARAMETERS)));
        previewCache.store(
                cacheKey, epochAtOpen, ctx.document(), ctx.source(), currentAllTargetMeshIds, session, preview);
        return preview;
    }

    /** Applies a model template to the active modeling document through the session authoring writer. */
    @Override
    public ModelTemplateService.ApplyResult apply(final ModelTemplateService.ApplyRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        final ModelTemplateFileSupport.ParsedTemplateId parsedId =
                ModelTemplateFileSupport.parseTemplateId(request.templateId());
        final String canonicalId = parsedId.canonicalId();
        final var op = ModelTemplateLifecycleEvent.Operation.APPLY;
        lifecycleEvents.veto(op, canonicalId).ifPresent(reason -> {
            throw new IllegalStateException("Model template apply was vetoed: " + reason);
        });
        lifecycleEvents.before(op, canonicalId);
        boolean succeeded = false;
        try {
            final HostContext ctx = hostContext();
            final ModelTemplateFileSupport.ResolvedTemplateFile templateFile =
                    ModelTemplateFileSupport.resolveTemplateFile(ctx.api().directories(), parsedId);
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
                        final ModelTemplateService.ApplyResult result =
                                NativeLegacyModelTemplateApplier.applyFile(this, fileName, templateModelFile);
                        invalidatePreviewCache();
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

    ClassLoader hostLoader() {
        return this.hostLoader;
    }

    String cubismVersion() {
        return this.cubismVersion;
    }

    boolean isAmbientScopeActive() {
        return this.authoringCoordinator.ambientScopeActive();
    }

    ModelTemplateService.ApplyResult applyModernFile(final String fileName, final File templateModelFile)
            throws ReflectiveOperationException {
        return applyResolvedFile(
                hostContext(),
                fileName,
                templateModelFile,
                List.of(),
                List.of(),
                false,
                ModelTemplateService.IdMergeMode.OVERWRITE,
                ModelTemplateService.MergeOptions.defaults());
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
        final List<String> currentAllTargetMeshIds = ids(list(ctx.source(), ALL_MESHES));
        final ModelTemplatePreviewSessionCache.PreviewSessionCacheKey cacheKey =
                previewCache.buildKey(canonicalId, modelFile, ctx.document(), ctx.source(), targetArtMeshIds);
        final ModelTemplatePreviewSessionCache.CachedPreviewSession cached =
                previewCache.lookup(cacheKey, ctx.document(), ctx.source(), currentAllTargetMeshIds, true);
        final TemplateSessionHandle session =
                cached != null ? cached.session() : openSession(ctx, modelFile, targetArtMeshIds);
        applyExplicitMappings(session, artMeshMappings, replaceAutoMappings);
        final List<ModelTemplateService.ArtMeshMapping> appliedMappings = readMappings(session);

        runApplyEngine(ctx.handles(), ctx.api(), session.session());

        final Object mergeConfig =
                NativeModelTemplateResolver.buildMergeConfig(ctx.api(), idMergeMode.name(), mergeOptions);
        final List<?> pairedTargetGuids = (List<?>) invoke(ctx.api().pairGetTargets(), session.pairManager());
        final ModelTemplateService.ApplyResult result = runApplyTransaction(
                canonicalId,
                idMergeMode,
                ctx.source(),
                appliedMappings,
                edit -> invoke(
                        ctx.api().mergeWrapperApply(), session.mergeWrapper(), edit, pairedTargetGuids, mergeConfig));
        invalidatePreviewCache();
        return result;
    }

    @FunctionalInterface
    interface TemplateMutation {
        Object apply(Object editGroup) throws ReflectiveOperationException;
    }

    ModelTemplateService.ApplyResult runApplyTransaction(
            final String canonicalId,
            final ModelTemplateService.IdMergeMode idMergeMode,
            final Object source,
            final List<ModelTemplateService.ArtMeshMapping> appliedMappings,
            final TemplateMutation mutation)
            throws ReflectiveOperationException {
        final Set<String> deformersBefore = new LinkedHashSet<>(ids(list(source, ALL_DEFORMERS)));
        final Set<String> parametersBefore = new LinkedHashSet<>(ids(list(source, ALL_PARAMETERS)));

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
                        final Object merged = mutation.apply(editRef.get());
                        final Object refreshedSource = merged == null ? source : merged;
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
                .verifyApplied(() -> NativeLegacyModelTemplateApplier.postconditionSatisfied(
                        deformersBefore, parametersBefore, deformersAfterRef.get(), parametersAfterRef.get()))
                .restored(() -> NativeLegacyModelTemplateApplier.templateChangesRestored(
                                source, addedDeformersRef.get(), addedParametersRef.get())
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

    /** Scans local and official template roots into detached metadata entries. */
    static List<ModelTemplateService.TemplateEntry> scanLibraries(final Path localRoot, final Path officialRoot) {
        return ModelTemplateFileSupport.scanLibraries(localRoot, officialRoot);
    }

    /** Deletes a validated local template folder under {@code localRoot}. */
    static boolean deleteLocalTemplate(final Path localRoot, final String safeName) throws IOException {
        return ModelTemplateFileSupport.deleteLocalTemplate(localRoot, safeName);
    }

    /** Validates that a template name is safe for use as a single subdirectory and filename stem. */
    static String validateTemplateName(final String name) {
        return ModelTemplateFileSupport.validateTemplateName(name);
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
        ModelTemplateFileSupport.writeMetadataJson(
                target, name, baseModelFileName, thumbnailFileName, description, author);
    }

    private static TemplateSessionHandle openSession(
            final HostContext ctx, final File templateCmo3File, final List<String> requestedTargetArtMeshIds)
            throws ReflectiveOperationException {
        return openSessionWithOptionalPreloadedTemplate(ctx, templateCmo3File, requestedTargetArtMeshIds, null);
    }

    private static TemplateSessionHandle openSessionWithOptionalPreloadedTemplate(
            final HostContext ctx,
            final File templateCmo3File,
            final List<String> requestedTargetArtMeshIds,
            final Object preloadedTemplateModel)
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
        final Object templateModel = preloadedTemplateModel != null
                ? preloadedTemplateModel
                : invoke(ctx.api().templateModelFactory(), ctx.api().templateModelCompanion(), templateCmo3File);
        final Object templateSource = invoke(ctx.api().templateModelSourceGetter(), templateModel);
        invoke(ctx.api().sessionSetTemplate(), session, templateModel);
        invoke(ctx.handles().setNameMethod(templateSource.getClass()), templateSource, TEMPLATE_MODEL_LABEL);
        invoke(ctx.api().sessionSetFile(), session, templateCmo3File);
        invoke(ctx.api().sessionInitPairing(), session);
        final Object pairManager = invoke(ctx.api().sessionGetPairManager(), session);
        return new TemplateSessionHandle(mergeWrapper, session, pairManager, templateSource, selectedMeshes, ctx.api());
    }

    /**
     * Preloads a template {@code .cmo3} off-EDT via {@code templateModelFactory}, returning
     * {@code null} to fall back to EDT loading on failure.
     *
     * <p><b>Verification boundary:</b> Verified via ASM bytecode thread-affinity assertions across
     * all 21 reviewed Cubism 5.0.00–5.3.05 JARs (5.0.x uses legacy on-EDT loading; 5.1.00–5.3.05
     * {@code templateModelFactory} does not touch Swing/AWT, {@code CEAppCtrl}, GL, or static
     * mutable fields). Unreviewed future hosts rely on exception fallback to the EDT.
     */
    private static Object tryPreloadTemplateModelOffEdt(
            final NativeModelTemplateResolver.ResolvedTemplateApi api, final File templateCmo3File) {
        try {
            return invoke(api.templateModelFactory(), api.templateModelCompanion(), templateCmo3File);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object loadTemplateModelWithEdtFallback(
            final NativeModelTemplateResolver.ResolvedTemplateApi api, final File tempModelFile)
            throws ReflectiveOperationException, IOException {
        if (SwingUtilities.isEventDispatchThread()) {
            return invoke(api.templateModelFactory(), api.templateModelCompanion(), tempModelFile);
        }
        final Object preloaded = tryPreloadTemplateModelOffEdt(api, tempModelFile);
        return preloaded != null
                ? preloaded
                : invokeOnEdt(() -> invoke(api.templateModelFactory(), api.templateModelCompanion(), tempModelFile));
    }

    @FunctionalInterface
    private interface EdtCallable<T> {
        T call() throws ReflectiveOperationException, IOException;
    }

    private static <T> T invokeOnEdt(final EdtCallable<T> action) throws ReflectiveOperationException, IOException {
        try {
            return EdtDispatch.callExact(
                    "model template EDT operation", EdtDispatch.DEFAULT_ACCEPT_TIMEOUT, action::call);
        } catch (ReflectiveOperationException | IOException | RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException(HOST_FAILURE, ex);
        }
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

    static void ensureModelImageTextureMode(final Object source) throws ReflectiveOperationException {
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
        return ModelTemplateFileSupport.writeThumbnailBytes(targetPng, renderThumbnailPngBytes(handles, modelSource));
    }

    private static byte[] renderThumbnailPngBytes(final LoaderHandles handles, final Object modelSource) {
        try {
            final Method renderDefault = handles.renderDefaultMethod(modelSource.getClass());
            if (renderDefault == null) {
                return null;
            }
            final Object writableImage =
                    invoke(renderDefault, null, modelSource, 0, 0, null, null, null, RENDER_DEFAULT_MASK, null);
            if (writableImage == null) {
                return null;
            }
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            final Method writePng = handles.writePngMethod(writableImage.getClass());
            invoke(writePng, writableImage, buffer);
            final byte[] bytes = buffer.toByteArray();
            return bytes.length == 0 ? null : bytes;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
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

    static Map<Object, String> idByGuid(final List<?> drawables) throws ReflectiveOperationException {
        final LinkedHashMap<Object, String> map = new LinkedHashMap<>();
        for (Object drawable : drawables) {
            map.put(call(drawable, GET_GUID), id(drawable));
        }
        return map;
    }

    record ActiveHostView(Object app, Object document, Object mode, Object model, Object source) {}

    ActiveHostView resolveActiveHostView(final LoaderHandles handles, final boolean requireActiveModel)
            throws ReflectiveOperationException {
        final HostTypes hostTypes = handles.hostTypes();
        final Object app = call(hostTypes.companionField().get(null), INSTANCE_GETTER);
        if (app == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object view = call(app, CURRENT_VIEW);
        if (view == null || !hostTypes.modelViewType().isInstance(view)) {
            throw requireActiveModel
                    ? new IllegalStateException(NO_ACTIVE_MODEL)
                    : new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object mode = call(app, CURRENT_MODE);
        if (mode == null || !hostTypes.mainModeType().isInstance(mode)) {
            throw requireActiveModel
                    ? new IllegalStateException(NO_ACTIVE_MODEL)
                    : new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object document = call(view, GET_DOC);
        final Object model = call(view, GET_MODEL);
        final Object source = model == null ? null : call(model, GET_SOURCE);
        if (requireActiveModel && (document == null || model == null || source == null)) {
            throw new IllegalStateException(NO_ACTIVE_MODEL);
        }
        return new ActiveHostView(app, document, mode, model, source);
    }

    private ExportHostContext exportHostContext() throws ReflectiveOperationException {
        final LoaderHandles handles = handles();
        // Verify the host provides Cubism's 5.1.00+ template subsystem via JSON-backed symbol table.
        NativeModelTemplateResolver.resolveDirectories(this.hostLoader, this.cubismVersion);
        final ActiveHostView active = resolveActiveHostView(handles, true);
        return new ExportHostContext(
                handles,
                active.mode(),
                active.source(),
                handles.saveModelMethod(active.source().getClass()));
    }

    private HostContext hostContext() throws ReflectiveOperationException {
        final LoaderHandles handles = handles();
        final NativeModelTemplateResolver.ResolvedTemplateApi api =
                NativeModelTemplateResolver.resolve(this.hostLoader, this.cubismVersion);
        final ActiveHostView active = resolveActiveHostView(handles, false);
        return new HostContext(
                this.hostLoader,
                handles,
                api,
                active.app(),
                active.document(),
                active.mode(),
                active.model(),
                active.source());
    }

    LoaderHandles handles() {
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

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return HostClassCache.load(loader, name, false);
    }

    static Object call(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Method method = HostHandleBinder.findMethod(receiver.getClass(), name);
        if (method == null) {
            throw new NoSuchMethodException(name);
        }
        return invoke(method, receiver);
    }

    static Object invoke(final Method method, final Object receiver, final Object... arguments)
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

    static List<?> list(final Object receiver, final String name) throws ReflectiveOperationException {
        return (List<?>) call(receiver, name);
    }

    private static String id(final Object value) throws ReflectiveOperationException {
        return (String) call(call(value, GET_ID), ID_STRING);
    }

    static List<String> ids(final List<?> values) throws ReflectiveOperationException {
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

    record HostTypes(Field companionField, Class<?> modelViewType, Class<?> mainModeType) {}

    static final class LoaderHandles {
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

    record TemplateSessionHandle(
            Object mergeWrapper,
            Object session,
            Object pairManager,
            Object templateSource,
            List<Object> selectedTargetMeshes,
            NativeModelTemplateResolver.ResolvedTemplateApi api) {}

    private record CapturedCreatePayload(byte[] thumbnailPngBytes) {}
}
