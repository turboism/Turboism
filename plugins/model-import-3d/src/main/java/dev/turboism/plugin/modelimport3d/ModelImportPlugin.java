package dev.turboism.plugin.modelimport3d;

import dev.turboism.plugin.modelimport3d.generator.ModelImportCommitter;
import dev.turboism.plugin.modelimport3d.generator.ModelImportPreparation;
import dev.turboism.plugin.modelimport3d.generator.NativeModelImport;
import dev.turboism.plugin.modelimport3d.generator.PreparedImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceImport;
import dev.turboism.plugin.modelimport3d.generator.SurfacePlacementAuthoring;
import dev.turboism.plugin.modelimport3d.generator.SurfaceWarpAuthoring;
import dev.turboism.plugin.modelimport3d.model.ImportProgress;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.AtlasSummary;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.LocalizedIllegalArgumentException;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.LocalizedIllegalStateException;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.LocalizedMessageCarrier;
import dev.turboism.plugin.modelimport3d.model.ModelObjectNames;
import dev.turboism.plugin.modelimport3d.model.ModelPreset;
import dev.turboism.plugin.modelimport3d.model.SurfaceImportRequest;
import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.plugin.modelimport3d.planner.ModelTextureAtlasPlanner;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceImportPlan;
import dev.turboism.plugin.modelimport3d.reader.ModelInputFiles;
import dev.turboism.plugin.modelimport3d.ui.ModelImportSwingUi;
import dev.turboism.plugin.modelimport3d.ui.ModelImportUi.PrepareProgress;
import dev.turboism.plugin.modelimport3d.ui.ModelImportUi.Ui;
import dev.turboism.plugin.modelimport3d.viewer.GlbViewerLoader;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.*;
import dev.turboism.sdk.ui.*;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import javax.swing.SwingUtilities;

/** User-mediated static model import using the same bounded engine as the native validation. */
public final class ModelImportPlugin implements TurboismPlugin {
    private static final int REQUEST_SUFFIX_HEX_LENGTH = 12;
    private static final int CANVAS_CENTER_PIXELS = 512;
    private static final int DEFAULT_CAMERA_SCALE = 200;
    private static final int FULL_CIRCLE_ANGLE_LIMIT = 180;
    private static final int PRESET_ACTION_ORDER = 110;
    private static final int IMPORT_ACTION_ORDER = 100;
    private static final int APPEARANCE_CHOICE_FACE_COLORS = 1;
    private static final int APPEARANCE_CHOICE_CANCEL = 2;
    private static final int IMPORT_CORE_WORKERS = 1;
    private static final int IMPORT_MAX_WORKERS = 2;
    private static final long IMPORT_KEEP_ALIVE_SECONDS = 30L;
    private static final int IMPORT_QUEUE_CAPACITY = 8;
    private static final String IMPORT_THREAD_PREFIX = "turboism-model-import-3d-";
    private static final String ACTION = "model-import-3d.import";
    private static final String PRESET_ACTION = "model-import-3d.import-preset";
    private static final int MAX_PARAMETER_STEM_LENGTH = 20;

    static SurfaceImportRequest requestForFile(SurfaceImportRequest base, String displayName, String suffix) {
        String name = displayName == null ? "Model" : displayName.strip();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        if (name.isBlank()) name = "Model";
        String stem = name.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("_+", "_");
        if (stem.isBlank() || stem.equals("_")) stem = "Model_" + Integer.toUnsignedString(name.hashCode(), 16);
        // Leave room for the import suffix, rotation axis and source-control index.
        if (stem.length() > MAX_PARAMETER_STEM_LENGTH) stem = stem.substring(0, MAX_PARAMETER_STEM_LENGTH);
        String prefix = "Param3D_" + stem + "_" + suffix;
        return new SurfaceImportRequest(
                name,
                new ParameterId(prefix + "_Yaw"),
                new ParameterId(prefix + "_Pitch"),
                base.camera(),
                base.yawLimit(),
                base.pitchLimit(),
                base.maxProjectedVertices(),
                base.roll().map(ignored -> new ParameterId(prefix + "_Roll")),
                base.labels());
    }

    static PreparedImport prepare(
            byte[] bytes, SurfaceImportRequest request, SurfaceBaseColorPlan.Appearance appearance) throws IOException {
        return ModelImportPreparation.prepare(bytes, request, appearance);
    }

    static ModelTextureAtlasPlanner.PlannedAtlas planAtlas(
            CubismModel target, PreparedImport prepared, IntFunction<String> pageNameProvider) {
        return ModelImportPreparation.planAtlas(target, prepared, pageNameProvider);
    }

    static PreparedImport finalizeEditableVertices(
            PreparedImport prepared, Function<ArtMeshGeometry, ArtMeshSourceTriangulation> preview) {
        return ModelImportPreparation.finalizeEditableVertices(prepared, preview);
    }

    private Ui ui;
    private PluginContext context;
    private volatile long epoch;
    private volatile boolean enabled;
    private final Object importExecutorLock = new Object();
    private ExecutorService importExecutor;
    private long busyEpoch;
    private volatile PrepareProgress activePrepareProgress;
    private volatile AtomicBoolean activePrepareCancelled;

    /** Creates a new {@code ModelImportPlugin} instance. */
    public ModelImportPlugin() {
        this(null);
    }

    ModelImportPlugin(Ui ui) {
        this.ui = ui;
    }

    private ExecutorService importExecutor() {
        synchronized (importExecutorLock) {
            if (importExecutor == null || importExecutor.isShutdown()) {
                final var threadNumber = new AtomicInteger(1);
                final var pool = new ThreadPoolExecutor(
                        IMPORT_CORE_WORKERS,
                        IMPORT_MAX_WORKERS,
                        IMPORT_KEEP_ALIVE_SECONDS,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(IMPORT_QUEUE_CAPACITY),
                        runnable -> {
                            final Thread thread =
                                    new Thread(runnable, IMPORT_THREAD_PREFIX + threadNumber.getAndIncrement());
                            thread.setDaemon(true);
                            return thread;
                        });
                pool.allowCoreThreadTimeOut(true);
                importExecutor = pool;
            }
            return importExecutor;
        }
    }

    private void shutdownImportExecutor() {
        final ExecutorService pool;
        synchronized (importExecutorLock) {
            pool = importExecutor;
            importExecutor = null;
        }
        if (pool != null) pool.shutdownNow();
    }

    @Override
    public void init(PluginContext value) {
        context = Objects.requireNonNull(value);
        if (ui == null) {
            ui = new ModelImportSwingUi(
                    () -> context != null ? context.localization() : null,
                    failure -> context.logger().warn("3D import preview failed: " + failure));
        }
    }

    private String text(String key, String fallback) {
        if (context == null) return fallback;
        try {
            var loc = context.localization();
            if (loc != null) {
                String val = loc.text(key);
                return key.equals(val) ? fallback : val;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private String format(String key, String fallback, Object... args) {
        if (context == null) return MessageFormat.format(fallback, args);
        try {
            var loc = context.localization();
            if (loc != null) {
                String pattern = loc.text(key);
                if (key.equals(pattern)) return MessageFormat.format(fallback, args);
                return loc.format(key, args);
            }
        } catch (Exception ignored) {
        }
        return MessageFormat.format(fallback, args);
    }

    @Override
    public void enable() {
        enabled = true;
        long token = ++epoch;
        registerActionAndMenu(
                PRESET_ACTION, "action.preset.label", "Import preset…", PRESET_ACTION_ORDER, () -> start(token, true));
        registerActionAndMenu(
                ACTION, "action.import.label", "Import 3D Model…", IMPORT_ACTION_ORDER, () -> start(token, false));
    }

    private void registerActionAndMenu(
            final String actionId,
            final String labelKey,
            final String fallbackLabel,
            final int order,
            final Runnable onInvoke) {
        context.disposableScope().register(context.actions().register(actionId, new ActionRegistry.Action() {
            @Override
            public String id() {
                return actionId;
            }

            @Override
            public String label() {
                return text(labelKey, fallbackLabel);
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> SwingUtilities.invokeLater(onInvoke);
            }
        }));
        context.disposableScope().register(context.menus().contribute(new MenuRegistry.MenuContribution() {
            @Override
            public String menuPath() {
                return "Turboism/" + text("menu.group", "3D Model") + "/" + text(labelKey, fallbackLabel);
            }

            @Override
            public String actionId() {
                return actionId;
            }

            @Override
            public int order() {
                return order;
            }
        }));
    }

    @Override
    public void disable() {
        enabled = false;
        ++epoch;
        final AtomicBoolean cancelled = activePrepareCancelled;
        activePrepareCancelled = null;
        if (cancelled != null) cancelled.set(true);
        final PrepareProgress progress = activePrepareProgress;
        activePrepareProgress = null;
        if (progress != null) progress.close();
        shutdownImportExecutor();
    }

    @Override
    public void shutdown() {
        disable();
    }

    private boolean active(long token) {
        return enabled && epoch == token;
    }

    private void start(long token, boolean fromPreset) {
        if (!active(token)) return;
        if (busyEpoch == token) {
            final PrepareProgress progress = activePrepareProgress;
            if (progress != null) progress.focus();
            return;
        }
        busyEpoch = token;
        try {
            var document = context.cubism()
                    .activeDocument()
                    .orElseThrow(() -> new LocalizedIllegalStateException(
                            "error.no-active-document", "Please open a model project first."));
            var target = context.cubism().model().active();
            SurfacePlacementAuthoring.canvasForm(
                    target.canvas().widthPixels(), target.canvas().heightPixels());
            if (!target.textures().supportsAppendTextureAtlasPages())
                throw new LocalizedIllegalStateException(
                        "error.texture-atlas-unavailable",
                        "Texture atlas feature is unavailable in the current environment.");
            if (fromPreset && ui.composesPresetPreview()) {
                final Optional<PreparedImport> confirmed = preparePresetInteractively(token, target);
                if (confirmed.isEmpty() || !active(token)) {
                    release(token);
                    return;
                }
                commit(token, document.documentId(), target, confirmed.orElseThrow(), true);
                release(token);
                return;
            }
            Optional<ModelPreset> preset = fromPreset ? ui.preset() : Optional.empty();
            if (fromPreset && (preset.isEmpty() || !active(token))) {
                release(token);
                return;
            }
            int choice = fromPreset ? 0 : ui.appearance();
            if (choice < 0 || choice == APPEARANCE_CHOICE_CANCEL || !active(token)) {
                release(token);
                return;
            }
            var appearance = choice == APPEARANCE_CHOICE_FACE_COLORS
                    ? SurfaceBaseColorPlan.Appearance.FACE_COLORS
                    : SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL;
            String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, REQUEST_SUFFIX_HEX_LENGTH);
            var request = importRequest(suffix);
            final ExecutorService workerPool = importExecutor();
            final AtomicBoolean runCancelled = new AtomicBoolean();
            final AtomicReference<PrepareProgress> runProgress = new AtomicReference<>();
            final BooleanSupplier isCancelled = () -> runCancelled.get() || !active(token);
            final BooleanSupplier isActive = () -> !runCancelled.get() && active(token);
            CompletionStage<Optional<PreparedImport>> pendingImport = fromPreset
                    ? preparePresetAsync(
                            preset.orElseThrow(), request, suffix, runCancelled, runProgress, isCancelled, workerPool)
                    : prepareFileAsync(
                            token,
                            request,
                            appearance,
                            suffix,
                            runCancelled,
                            runProgress,
                            isCancelled,
                            isActive,
                            workerPool);
            pendingImport.whenComplete((prepared, failure) -> SwingUtilities.invokeLater(() -> {
                closePrepareProgress(runCancelled, runProgress);
                if (!active(token)) return;
                try {
                    if (runCancelled.get() || isCancellation(failure)) return;
                    if (failure != null) throw new CompletionException(failure);
                    if (prepared.isPresent())
                        commit(token, document.documentId(), target, prepared.orElseThrow(), false);
                } catch (Exception error) {
                    show(error);
                } finally {
                    release(token);
                }
            }));
        } catch (Exception failure) {
            release(token);
            show(failure);
        }
    }

    private CompletionStage<Optional<PreparedImport>> preparePresetAsync(
            final ModelPreset selectedPreset,
            final SurfaceImportRequest request,
            final String suffix,
            final AtomicBoolean runCancelled,
            final AtomicReference<PrepareProgress> runProgress,
            final BooleanSupplier isCancelled,
            final ExecutorService workerPool) {
        String presetName = text(selectedPreset.labelKey(), selectedPreset.fallbackLabel());
        var presetRequest = requestForFile(request, presetName + ".glb", suffix);
        openPrepareProgress(runCancelled, runProgress, text("progress.preparing-geometry", "Preparing 3D geometry…"));
        return CompletableFuture.supplyAsync(
                () -> {
                    if (isCancelled.getAsBoolean()) return Optional.empty();
                    try {
                        return Optional.of(new PreparedImport(
                                null,
                                null,
                                null,
                                null,
                                NativeModelImport.preparePreset(selectedPreset, presetRequest, isCancelled)));
                    } catch (Exception failure) {
                        throw new CompletionException(failure);
                    }
                },
                workerPool);
    }

    private CompletionStage<Optional<PreparedImport>> prepareFileAsync(
            final long token,
            final SurfaceImportRequest request,
            final SurfaceBaseColorPlan.Appearance appearance,
            final String suffix,
            final AtomicBoolean runCancelled,
            final AtomicReference<PrepareProgress> runProgress,
            final BooleanSupplier isCancelled,
            final BooleanSupplier isActive,
            final ExecutorService workerPool) {
        var files = context.userFiles();
        return files.request(new UserFileRequest(
                        "import-model-" + suffix,
                        text("file.chooser.title", "Select GLB, glTF, OBJ, or model ZIP"),
                        List.of("glb", "gltf", "obj", "zip"),
                        UserFileMode.READ,
                        UserFileLifetime.ONE_OPERATION))
                .thenCompose(selected -> {
                    if (selected.status() == UserFileRequestStatus.CANCELED)
                        return CompletableFuture.completedFuture(Optional.<PreparedImport>empty());
                    if (selected.status() != UserFileRequestStatus.GRANTED)
                        throw new CompletionException(new LocalizedIllegalStateException(
                                "error.file-select", "Could not select file: {0}", selected.status()));
                    if (!active(token)) {
                        selected.handle().orElseThrow().close();
                        return CompletableFuture.completedFuture(Optional.<PreparedImport>empty());
                    }
                    var handle = selected.handle().orElseThrow();
                    var fileRequest = requestForFile(request, handle.displayName(), suffix);
                    openPrepareProgress(runCancelled, runProgress, text("progress.reading", "Reading model file…"));
                    CompletionStage<UserFileReadResult<byte[]>> pending;
                    try {
                        pending = files.readBytesBounded(handle, NativeModelImport.MAX_BYTES);
                    } catch (RuntimeException failure) {
                        handle.close();
                        throw failure;
                    }
                    return pending.whenComplete((value, error) -> handle.close())
                            .thenCompose(read -> {
                                if (isCancelled.getAsBoolean())
                                    return CompletableFuture.completedFuture(Optional.<PreparedImport>empty());
                                if (read.truncated())
                                    throw new CompletionException(new LocalizedIllegalArgumentException(
                                            "error.character-file-too-large", "GLB model exceeds the 128 MiB limit."));
                                byte[] bytes = read.value()
                                        .orElseThrow(() -> new LocalizedIllegalStateException(
                                                "error.file-read", "Could not read the selected model."));
                                if (ModelImportPreparation.needsNativeSourceImport(bytes)) {
                                    updatePrepareMessage(
                                            runProgress,
                                            runCancelled,
                                            text("progress.preparing-geometry", "Preparing 3D geometry…"));
                                    return CompletableFuture.supplyAsync(
                                            () -> {
                                                if (isCancelled.getAsBoolean()) return Optional.<PreparedImport>empty();
                                                try {
                                                    return Optional.of(new PreparedImport(
                                                            null,
                                                            null,
                                                            null,
                                                            null,
                                                            NativeModelImport.prepare(
                                                                    bytes, fileRequest, appearance, isCancelled)));
                                                } catch (Exception error) {
                                                    throw new CompletionException(error);
                                                }
                                            },
                                            workerPool);
                                }
                                updatePrepareMessage(
                                        runProgress,
                                        runCancelled,
                                        text("progress.normalizing", "Normalizing model files…"));
                                return ModelInputFiles.normalize(
                                                bytes,
                                                files,
                                                "import-model-" + suffix,
                                                isActive,
                                                context.localization(),
                                                workerPool)
                                        .thenApplyAsync(
                                                normalized -> {
                                                    if (normalized.isEmpty() || isCancelled.getAsBoolean())
                                                        return Optional.<PreparedImport>empty();
                                                    updatePrepareMessage(
                                                            runProgress,
                                                            runCancelled,
                                                            text(
                                                                    "progress.preparing-geometry",
                                                                    "Preparing 3D geometry…"));
                                                    try {
                                                        byte[] source = normalized.orElseThrow();
                                                        var plan = prepare(source, fileRequest, appearance);
                                                        if (isCancelled.getAsBoolean())
                                                            return Optional.<PreparedImport>empty();
                                                        var scene = plan.character() != null
                                                                ? plan.character()
                                                                        .materials()
                                                                        .scene()
                                                                : GlbViewerLoader.load(source, isCancelled);
                                                        return Optional.of(new PreparedImport(
                                                                plan.simple(),
                                                                plan.layered(),
                                                                plan.vertices(),
                                                                plan.optimization(),
                                                                plan.character(),
                                                                scene));
                                                    } catch (Exception failure) {
                                                        throw new CompletionException(failure);
                                                    }
                                                },
                                                workerPool);
                            });
                });
    }

    private void openPrepareProgress(
            final AtomicBoolean runCancelled,
            final AtomicReference<PrepareProgress> holder,
            final String initialMessage) {
        final PrepareProgress progress =
                ui.createPrepareProgress(text("progress.title", "Importing 3D model"), initialMessage);
        holder.set(progress);
        activePrepareCancelled = runCancelled;
        activePrepareProgress = progress;
        progress.show(text("dialog.appearance.option.cancel", "Cancel"), () -> {
            runCancelled.set(true);
            progress.setMessage(text("progress.cancelling", "Cancelling…"));
        });
    }

    private static void updatePrepareMessage(
            final AtomicReference<PrepareProgress> holder, final AtomicBoolean runCancelled, final String message) {
        SwingUtilities.invokeLater(() -> {
            final PrepareProgress progress = holder.get();
            if (progress != null && !runCancelled.get()) {
                progress.setMessage(message);
            }
        });
    }

    private void closePrepareProgress(final AtomicBoolean runCancelled, final AtomicReference<PrepareProgress> holder) {
        if (activePrepareCancelled == runCancelled) {
            activePrepareCancelled = null;
        }
        final PrepareProgress progress = holder.getAndSet(null);
        if (progress != null) {
            if (activePrepareProgress == progress) {
                activePrepareProgress = null;
            }
            progress.close();
        }
    }

    private static boolean isCancellation(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof CancellationException) {
                return true;
            }
            if (current instanceof CompletionException || current instanceof ExecutionException) {
                current = current.getCause();
            } else {
                return false;
            }
        }
        return false;
    }

    private SurfaceImportRequest importRequest(String suffix) {
        return new SurfaceImportRequest(
                text("model.default-name", "3D Model"),
                new ParameterId("Param3DYaw" + suffix),
                new ParameterId("Param3DPitch" + suffix),
                new SurfaceProjection.Camera(
                        CANVAS_CENTER_PIXELS,
                        CANVAS_CENTER_PIXELS,
                        DEFAULT_CAMERA_SCALE,
                        new SurfaceProjection.Vertex(0, 0, 0)),
                FULL_CIRCLE_ANGLE_LIMIT,
                FULL_CIRCLE_ANGLE_LIMIT,
                SurfaceImportPlan.MAX_PROJECTED_VERTICES,
                Optional.of(new ParameterId("Param3DRoll" + suffix)),
                ModelObjectNames.labels(this::text));
    }

    private Optional<PreparedImport> preparePresetInteractively(long token, CubismModel target) {
        final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, REQUEST_SUFFIX_HEX_LENGTH);
        final var request = importRequest(suffix);
        final int existingPages = target.textures().textureAtlases().size();
        return ui.composePresetImport(
                preset -> {
                    if (!active(token)) throw new IllegalStateException("import cancelled");
                    final String presetName = text(preset.labelKey(), preset.fallbackLabel());
                    final var presetRequest = requestForFile(request, presetName + ".glb", suffix);
                    try {
                        return new PreparedImport(
                                null,
                                null,
                                null,
                                null,
                                NativeModelImport.preparePreset(preset, presetRequest, () -> !active(token)));
                    } catch (IOException failure) {
                        throw new IllegalStateException(failure.getMessage(), failure);
                    }
                },
                prepared -> ui.describePrepared(
                        prepared, atlasSummary(target, prepared, preparedRequestName(prepared), existingPages)));
    }

    private AtlasSummary atlasSummary(
            CubismModel target, PreparedImport prepared, String requestName, int existingPages) {
        IntFunction<String> pageNames =
                pageIndex -> format("atlas.page-name", "{0} Atlas {1}", requestName, existingPages + pageIndex + 1);
        final var plan = planAtlas(target, prepared, pageNames);
        return new AtlasSummary(plan.pageCount(), plan.pageWidth(), plan.pageHeight());
    }

    private static String preparedRequestName(PreparedImport prepared) {
        return prepared.character() != null
                ? prepared.character().geometry().request().name()
                : prepared.simple() != null
                        ? prepared.simple().request.name()
                        : prepared.vertices() != null
                                ? prepared.vertices().request().name()
                                : prepared.layered().surface().request.name();
    }

    private static int stageCount(PreparedImport prepared) {
        if (prepared.character() != null) return ImportProgress.characterStages();
        if (prepared.simple() != null) return SurfaceImport.Stage.values().length;
        if (prepared.layered() != null) return SurfaceWarpAuthoring.Stage.values().length;
        return 0;
    }

    private void release(long token) {
        if (busyEpoch == token) busyEpoch = 0;
    }

    private void commit(
            long token, String documentId, CubismModel target, PreparedImport prepared, boolean alreadyConfirmed) {
        requireTarget(token, documentId, target);
        if (prepared.vertices() != null) {
            prepared = finalizeEditableVertices(prepared, geometry -> {
                requireTarget(token, documentId, target);
                var result = target.drawables().previewSourceTriangulation(geometry);
                requireTarget(token, documentId, target);
                return result;
            });
        }
        String requestName = preparedRequestName(prepared);
        int existingCount = target.textures().textureAtlases().size();
        IntFunction<String> pageNames =
                pageIdx -> format("atlas.page-name", "{0} Atlas {1}", requestName, existingCount + pageIdx + 1);

        var atlasPlan = planAtlas(target, prepared, pageNames);
        var atlasSummary = new AtlasSummary(atlasPlan.pageCount(), atlasPlan.pageWidth(), atlasPlan.pageHeight());

        boolean confirmed = alreadyConfirmed || ui.confirmImport(prepared, atlasSummary);
        if (!confirmed) return;
        requireTarget(token, documentId, target);

        var transactions = context.cubism().authoringTransactions();
        final PreparedImport finalPrepared = prepared;
        final ImportProgress progress = new ImportProgress(
                text("progress.title", "Importing 3D model"),
                text("progress.preparing", "Preparing…"),
                step -> format("progress.step", "Writing the model ({0}/{1})", step[0], step[1]),
                mesh -> format("progress.mesh", "Creating meshes ({0}/{1})", mesh[0], mesh[1]),
                text("progress.writing", "Writing the model…"),
                stageCount(prepared));
        progress.show();
        final AuthoringTransactionResult<Void> result;
        try {
            result = transactions.execute(AuthoringTransactionOptions.of("Import 3D " + requestName), () -> {
                ModelImportCommitter.assembleInTransaction(
                        target,
                        finalPrepared,
                        atlasPlan,
                        requestName,
                        transactions,
                        progress,
                        context.logger(),
                        () -> requireTarget(token, documentId, target));
                return null;
            });
        } finally {
            progress.close();
        }
        if (result.outcome() != AuthoringTransactionOutcome.COMMITTED) {
            String diag = result.diagnosticId().map(id -> " (" + id + ")").orElse("");
            throw new LocalizedIllegalStateException(
                    "error.transaction-uncommitted", "Import incomplete: {0}{1}", result.outcome(), diag);
        }
        ui.message(
                prepared.character() != null
                                || prepared.vertices() != null
                                || prepared.layered() != null
                                        && prepared.layered()
                                                .surface()
                                                .request
                                                .roll()
                                                .isPresent()
                        ? text(
                                "success.xyz-rotation",
                                "Import complete. Drag the added X / Y / Z rotation parameters (±180° each) to rotate a full circle.\nSelect the \"Overall Positioning\" deformer to move or scale.")
                        : text(
                                "success.yaw-pitch",
                                "Import complete. Drag the added Yaw / Pitch parameters to rotate."),
                false);
    }

    private void requireTarget(long token, String documentId, CubismModel target) {
        if (!active(token)
                || !context.cubism()
                        .activeDocument()
                        .map(d -> d.documentId().equals(documentId))
                        .orElse(false)
                || !context.cubism().model().active().id().equals(target.id()))
            throw new LocalizedIllegalStateException(
                    "error.target-switched", "The target document was changed. Please initiate the import again.");
        target.canvas();
    }

    private void show(Throwable failure) {
        while (failure.getCause() != null && failure instanceof CompletionException) failure = failure.getCause();
        context.logger().warn("3D import failed: " + failure);

        final String userMessage;
        if (failure instanceof LocalizedMessageCarrier carrier) {
            userMessage = carrier.messageArgs().length == 0
                    ? text(carrier.messageKey(), carrier.getMessage())
                    : format(carrier.messageKey(), carrier.getMessage(), carrier.messageArgs());
        } else {
            String raw = failure.getMessage();
            if (raw == null || raw.isBlank() || containsCjk(raw)) {
                userMessage =
                        text("error.generic-failure", "3D model import failed. Please check the file or try again.");
            } else {
                userMessage = raw;
            }
        }
        ui.message(userMessage, true);
    }

    private static boolean containsCjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }
}
