package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Dual-generation runtime bridge for {@link NativeExpressionPoseService}.
 *
 * <p>Adapts both Cubism Original Workflow generations via {@link OwExpressionPoseHostProfile}:
 * <ul>
 *   <li>Generation v1 ({@code OWData_Project}, {@code OWData_Expression}, {@code OWData_Pose},
 *       {@code OWPreviewWidget#setExpression(OWData_Expression)}, {@code thisDataToPoseImpl}).</li>
 *   <li>Generation v2 ({@code OWExpressionMotionEditableEntry}, {@code OWPoseEditableEntry},
 *       {@code OWPreviewWidget#setExpression(OWExpressionMotionEditableEntry)} or preview controller
 *       {@code sdkWrapper} dispatch, {@code reflectDataToSdkAndInitialize}).</li>
 * </ul>
 *
 * <p>All live operations execute on {@link dev.turboism.adapter.cubism.editor.host.EditorHostThread}
 * and fail closed with {@link IllegalStateException} when {@code OWViewer} is closed or no project
 * is loaded.</p>
 */
public final class NativeExpressionPoseBridge {

    private static final String OP_WINDOW_STATE = "Read OW viewer window state";
    private static final String OP_OPEN_WINDOW = "Open OW viewer window";
    private static final String OP_CLOSE_WINDOW = "Close OW viewer window";
    private static final String OP_OPEN_PROJECT = "Open native OW project";
    private static final String OP_SAVE_PROJECT = "Save native OW project";
    private static final String OP_CREATE_EXPRESSION = "Create native OW expression";
    private static final String OP_IMPORT_EXPRESSION = "Import native OW expression";
    private static final String OP_DELETE_EXPRESSION = "Delete native OW expression";
    private static final String OP_CREATE_POSE = "Create native OW pose";
    private static final String OP_IMPORT_POSE = "Import native OW pose";
    private static final String OP_DELETE_POSE = "Delete native OW pose";
    private static final String OP_LIST_EXPRESSIONS = "List native OW expressions";
    private static final String OP_READ_EXPRESSION = "Read native OW expression";
    private static final String OP_UPDATE_EXPRESSION = "Update native OW expression";
    private static final String OP_SAVE_EXPRESSION = "Save native OW expression";
    private static final String OP_SAVE_EXPRESSION_TO = "Save native OW expression to";
    private static final String OP_READ_POSE = "Read native OW pose";
    private static final String OP_UPDATE_POSE = "Update native OW pose";
    private static final String OP_SAVE_POSE = "Save native OW pose";
    private static final String OP_SAVE_POSE_TO = "Save native OW pose to";
    private static final String OP_PREVIEW_EXPRESSION = "Preview native OW expression";
    private static final String OP_SYNC_POSE_PREVIEW = "Sync native OW pose preview";

    private static final long DEFAULT_LIFECYCLE_TIMEOUT_MS = 5_000L;

    private static final String ERR_VIEWER_CLOSED =
            "Cubism Original Workflow Viewer (OWViewer) is not open. Open OWViewer with a loaded project first.";
    private static final String ERR_NO_PROJECT =
            "No Original Workflow project (OWData_Project) is currently loaded in OWViewer.";
    private static final String ERR_EXPRESSION_NOT_FOUND = "Expression not found in active OW project: ";
    private static final String ERR_EXPRESSION_EXISTS = "Expression already exists in active OW project: ";
    private static final String ERR_POSE_NOT_LOADED = "No pose asset is currently loaded in the active OW project.";
    private static final String ERR_PARAM_NOT_FOUND = "Expression parameter not found: ";
    private static final String ERR_PART_NOT_FOUND = "Pose part row not found: ";
    private static final String ERR_PREVIEW_UNAVAILABLE = "OWPreviewWidget or preview controller is unavailable.";
    private static final String ERR_APP_PROJECT_UNAVAILABLE = "OW v2 application project is unavailable.";

    private static final String V1_ACTIVE_PARAMS_GETTER = "getActiveExprParams";
    private static final String V1_INACTIVE_PARAMS_GETTER = "getInActiveExprParams";
    private static final String V1_SET_DIRTY = "setDirty";
    private static final String EXP3_SUFFIX = ".exp3.json";
    private static final String POSE3_SUFFIX = ".pose3.json";
    private static final String DEFAULT_POSE_FILE = "pose.pose3.json";

    private static final AtomicReference<String> ACTIVE_HOST_VERSION = new AtomicReference<>();
    private static final AtomicReference<ClassLoader> HOST_CLASS_LOADER = new AtomicReference<>();

    private final OwExpressionPoseHostProfile profile;
    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final LifecycleDriver lifecycleDriver;
    private final long lifecycleTimeoutMs;
    private final AtomicReference<String> lastPreviewExpression = new AtomicReference<>("");

    /** Host lifecycle driver used by {@link NativeExpressionPoseBridge} and injectable for tests. */
    interface LifecycleDriver {

        void openWindow(NativeOwWindowController.LiveOwSession existingSession);

        void closeWindow(NativeOwWindowController.LiveOwSession existingSession);

        void openProject(File model3JsonFile);

        default Object newHostInstance(final String className, final ClassLoader fallbackLoader) {
            return instantiateHostClass(className, fallbackLoader);
        }

        default Object resolveAssetIoReader(
                final OwExpressionPoseHostProfile profile, final ClassLoader fallbackLoader) {
            return loadV2AssetIoReader(profile, fallbackLoader);
        }
    }

    NativeExpressionPoseBridge(
            final OwExpressionPoseHostProfile profile,
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier) {
        this(
                profile,
                sessionSupplier,
                defaultLifecycleDriver(profile, HOST_CLASS_LOADER.get()),
                DEFAULT_LIFECYCLE_TIMEOUT_MS);
    }

    NativeExpressionPoseBridge(
            final OwExpressionPoseHostProfile profile,
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final LifecycleDriver lifecycleDriver,
            final long lifecycleTimeoutMs) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.lifecycleDriver = Objects.requireNonNull(lifecycleDriver, "lifecycleDriver");
        this.lifecycleTimeoutMs = Math.max(0L, lifecycleTimeoutMs);
    }

    private static LifecycleDriver defaultLifecycleDriver(
            final OwExpressionPoseHostProfile profile, final ClassLoader hostLoader) {
        return new LifecycleDriver() {
            @Override
            public void openWindow(final NativeOwWindowController.LiveOwSession existingSession) {
                NativeOwWindowController.openViewerWindow(profile, hostLoader, existingSession);
            }

            @Override
            public void closeWindow(final NativeOwWindowController.LiveOwSession existingSession) {
                NativeOwWindowController.closeViewerWindow(profile, hostLoader, existingSession);
            }

            @Override
            public void openProject(final File model3JsonFile) {
                NativeOwWindowController.openProjectFile(profile, hostLoader, model3JsonFile);
            }
        };
    }

    /**
     * Registers the admitted host version and class loader for live runtime resolution.
     *
     * @param cubismVersion admitted reviewed Cubism Editor version string, or {@code null} to leave unchanged
     * @param hostClassLoader host Cubism class loader, or {@code null} to leave unchanged
     */
    public static void configureHost(final String cubismVersion, final ClassLoader hostClassLoader) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            ACTIVE_HOST_VERSION.set(cubismVersion);
        }
        if (hostClassLoader != null) {
            HOST_CLASS_LOADER.set(hostClassLoader);
        }
    }

    /**
     * Creates a bridge bound to the currently configured reviewed Cubism host version.
     *
     * @return live delegating {@link NativeExpressionPoseService}
     */
    public static NativeExpressionPoseService createLiveService() {
        return new LiveDelegatingService();
    }

    static NativeExpressionPoseBridge forTesting(
            final OwExpressionPoseHostProfile profile,
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier) {
        return new NativeExpressionPoseBridge(profile, sessionSupplier);
    }

    static NativeExpressionPoseBridge forTesting(
            final OwExpressionPoseHostProfile profile,
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final LifecycleDriver lifecycleDriver,
            final long lifecycleTimeoutMs) {
        return new NativeExpressionPoseBridge(profile, sessionSupplier, lifecycleDriver, lifecycleTimeoutMs);
    }

    NativeExpressionPoseService asService() {
        return new BoundService(this);
    }

    NativeExpressionPoseService.ViewerWindowState windowState() {
        return NativeOwWindowController.onHostThread(OP_WINDOW_STATE, this::readWindowState);
    }

    NativeExpressionPoseService.ViewerWindowState openWindow() {
        NativeOwWindowController.onHostThread(OP_OPEN_WINDOW, () -> {
            lifecycleDriver.openWindow(sessionSupplier.get());
            return null;
        });
        NativeOwWindowController.awaitConditionEventDriven(
                () -> NativeOwWindowController.onHostThread(OP_WINDOW_STATE, this::readWindowState)
                        .open(),
                lifecycleTimeoutMs);
        return windowState();
    }

    NativeExpressionPoseService.ViewerWindowState closeWindow() {
        NativeOwWindowController.onHostThread(OP_CLOSE_WINDOW, () -> {
            lifecycleDriver.closeWindow(sessionSupplier.get());
            lastPreviewExpression.set("");
            return null;
        });
        NativeOwWindowController.awaitConditionEventDriven(
                () -> !NativeOwWindowController.onHostThread(OP_WINDOW_STATE, this::readWindowState)
                        .open(),
                lifecycleTimeoutMs);
        return windowState();
    }

    NativeExpressionPoseService.ViewerWindowState openProject(final Path model3JsonFile) {
        Objects.requireNonNull(model3JsonFile, "model3JsonFile");
        NativeOwWindowController.onHostThread(OP_OPEN_PROJECT, () -> {
            lifecycleDriver.openProject(model3JsonFile.toFile());
            lastPreviewExpression.set("");
            return null;
        });
        NativeOwWindowController.awaitConditionEventDriven(
                () -> NativeOwWindowController.onHostThread(OP_WINDOW_STATE, this::readWindowState)
                        .projectLoaded(),
                lifecycleTimeoutMs);
        return windowState();
    }

    NativeExpressionPoseService.ViewerWindowState saveProject() {
        return NativeOwWindowController.onHostThread(OP_SAVE_PROJECT, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            OwProjectPersistenceSupport.saveProjectToCurrentPath(
                    session.project(),
                    profile.projectModelPathGetter(),
                    profile.projectSaveExeMethod(),
                    profile.projectDirtySetter());
            return readWindowState();
        });
    }

    NativeExpressionPoseService.ViewerWindowState saveProjectAs(final Path targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        return NativeOwWindowController.onHostThread(OP_SAVE_PROJECT, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            OwProjectPersistenceSupport.saveProjectAs(
                    session.project(),
                    profile.projectModelPathSetter(),
                    profile.projectSaveExeMethod(),
                    profile.projectDirtySetter(),
                    targetFile);
            return readWindowState();
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot createExpression(
            final String expressionName, final String fileName) {
        requireNonBlank(expressionName, "expressionName");
        final String resolvedFileName = normalizeAssetFileName(fileName, expressionName, EXP3_SUFFIX);
        return NativeOwWindowController.onHostThread(OP_CREATE_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            if (findExpressionOrNull(session.project(), expressionName) != null) {
                throw new IllegalArgumentException(ERR_EXPRESSION_EXISTS + expressionName);
            }
            if (profile.isV1()) {
                createV1Expression(session.project(), expressionName);
            } else {
                final Object appProject = requireAppProject(session.project());
                invokeStatus(
                        appProject,
                        profile.exprCreateMethod(),
                        OP_CREATE_EXPRESSION + " '" + expressionName + "'",
                        expressionName,
                        resolvedFileName);
            }
            return snapshotExpression(findExpression(session.project(), expressionName));
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot importExpression(
            final String expressionName, final Path sourceFile) {
        requireNonBlank(expressionName, "expressionName");
        Objects.requireNonNull(sourceFile, "sourceFile");
        return NativeOwWindowController.onHostThread(OP_IMPORT_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final File file = sourceFile.toFile();
            if (profile.isV1()) {
                importV1Expression(session, expressionName, file);
            } else {
                final Object appProject = requireAppProject(session.project());
                final String operation = OP_IMPORT_EXPRESSION + " '" + expressionName + "'";
                if (profile.assetIoProviderClass() != null) {
                    final Object reader = lifecycleDriver.resolveAssetIoReader(
                            profile, appProject.getClass().getClassLoader());
                    invokeStatus(appProject, profile.exprImportMethod(), operation, expressionName, file, reader);
                } else {
                    invokeStatus(appProject, profile.exprImportMethod(), operation, expressionName, file);
                }
            }
            return snapshotExpression(findExpression(session.project(), expressionName));
        });
    }

    NativeExpressionPoseService.ViewerWindowState deleteExpression(final String expressionName) {
        requireNonBlank(expressionName, "expressionName");
        return NativeOwWindowController.onHostThread(OP_DELETE_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object entry = findExpression(session.project(), expressionName);
            if (profile.isV1()) {
                invoke(entry, profile.exprDeleteMethod());
                final Object rawList = invokeOrNull(session.project(), profile.appProjectExprListGetter());
                if (rawList instanceof List<?> list) {
                    list.remove(entry);
                }
                invokeOrNull(session.project(), profile.projectDirtySetter(), Boolean.TRUE);
            } else {
                final Object appProject = requireAppProject(session.project());
                invoke(appProject, profile.exprDeleteMethod(), expressionName);
            }
            if (expressionName.equals(lastPreviewExpression.get())) {
                lastPreviewExpression.set("");
            }
            return readWindowState();
        });
    }

    NativeExpressionPoseService.PoseSnapshot createPose(final String fileName) {
        final String resolvedFileName = (fileName == null || fileName.isBlank())
                ? DEFAULT_POSE_FILE
                : ensureSuffix(fileName.trim(), POSE3_SUFFIX);
        return NativeOwWindowController.onHostThread(OP_CREATE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            if (profile.isV1()) {
                createV1Pose(session.project());
            } else {
                final Object appProject = requireAppProject(session.project());
                invokeStatus(
                        appProject,
                        profile.poseCreateMethod(),
                        OP_CREATE_POSE + " " + resolvedFileName,
                        resolvedFileName);
            }
            return snapshotPose(requirePose(session.project()));
        });
    }

    NativeExpressionPoseService.PoseSnapshot importPose(final Path sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        return NativeOwWindowController.onHostThread(OP_IMPORT_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final File file = sourceFile.toFile();
            if (profile.isV1()) {
                importV1Pose(session, file);
            } else {
                final Object appProject = requireAppProject(session.project());
                final String operation = OP_IMPORT_POSE + " " + file.getName();
                if (profile.assetIoProviderClass() != null) {
                    final Object reader = lifecycleDriver.resolveAssetIoReader(
                            profile, appProject.getClass().getClassLoader());
                    invokeStatus(appProject, profile.poseImportMethod(), operation, file, reader);
                } else {
                    invokeStatus(appProject, profile.poseImportMethod(), operation, file);
                }
            }
            return snapshotPose(requirePose(session.project()));
        });
    }

    NativeExpressionPoseService.ViewerWindowState deletePose() {
        return NativeOwWindowController.onHostThread(OP_DELETE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            if (profile.isV1()) {
                invoke(poseObj, profile.poseDeleteMethod());
                if (resolvePose(session.project()) != null) {
                    invokeNullable(session.project(), profile.poseSetMethod(), Object.class, null);
                }
                invokeOrNull(session.project(), profile.projectDirtySetter(), Boolean.TRUE);
            } else {
                final Object appProject = requireAppProject(session.project());
                invoke(appProject, profile.poseDeleteMethod());
            }
            return readWindowState();
        });
    }

    List<NativeExpressionPoseService.ExpressionSnapshot> listExpressions() {
        return NativeOwWindowController.onHostThread(OP_LIST_EXPRESSIONS, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final List<Object> entries = resolveExpressions(session.project());
            final List<NativeExpressionPoseService.ExpressionSnapshot> snapshots = new ArrayList<>(entries.size());
            for (final Object entry : entries) {
                snapshots.add(snapshotExpression(entry));
            }
            return List.copyOf(snapshots);
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot expression(final String expressionName) {
        requireNonBlank(expressionName, "expressionName");
        return NativeOwWindowController.onHostThread(OP_READ_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            return snapshotExpression(findExpression(session.project(), expressionName));
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot updateExpression(
            final NativeExpressionPoseService.ExpressionUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        return NativeOwWindowController.onHostThread(OP_UPDATE_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object entry = findExpression(session.project(), request.expressionName());
            if (profile.isV1()) {
                applyV1ExpressionUpdate(entry, request);
            } else {
                applyV2ExpressionUpdate(entry, request);
            }
            return snapshotExpression(entry);
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot saveExpression(final String expressionName) {
        requireNonBlank(expressionName, "expressionName");
        return NativeOwWindowController.onHostThread(OP_SAVE_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object entry = findExpression(session.project(), expressionName);
            if (profile.isV1()) {
                invoke(entry, profile.exprSaveMethod());
            } else {
                final String operation = OP_SAVE_EXPRESSION + " '" + expressionName + "'";
                saveV2Asset(entry, profile.exprFileGetter(), profile.exprSaveMethod(), operation);
            }
            return snapshotExpression(entry);
        });
    }

    NativeExpressionPoseService.ExpressionSnapshot saveExpressionTo(
            final String expressionName, final Path targetFile) {
        requireNonBlank(expressionName, "expressionName");
        Objects.requireNonNull(targetFile, "targetFile");
        return NativeOwWindowController.onHostThread(OP_SAVE_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object entry = findExpression(session.project(), expressionName);
            final String operation = OP_SAVE_EXPRESSION_TO + " '" + expressionName + "'";
            if (profile.isV1()) {
                invoke(entry, profile.exprSaveToMethod(), targetFile.toFile());
            } else {
                saveV2AssetTo(session.project(), entry, profile.exprSaveToMethod(), targetFile, operation);
            }
            return snapshotExpression(entry);
        });
    }

    NativeExpressionPoseService.PoseSnapshot pose() {
        return NativeOwWindowController.onHostThread(OP_READ_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = resolvePose(session.project());
            if (poseObj == null) {
                return new NativeExpressionPoseService.PoseSnapshot(
                        false, false, "", null, false, List.of(), List.of());
            }
            return snapshotPose(poseObj);
        });
    }

    NativeExpressionPoseService.PoseSnapshot updatePose(final NativeExpressionPoseService.PoseUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        return NativeOwWindowController.onHostThread(OP_UPDATE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            applyPoseUpdate(poseObj, request);
            invoke(poseObj, profile.poseSyncMethod());
            return snapshotPose(poseObj);
        });
    }

    NativeExpressionPoseService.PoseSnapshot savePose() {
        return NativeOwWindowController.onHostThread(OP_SAVE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            if (profile.isV1()) {
                invoke(poseObj, profile.poseSaveMethod());
            } else {
                saveV2Asset(poseObj, profile.poseFileGetter(), profile.poseSaveMethod(), OP_SAVE_POSE);
            }
            return snapshotPose(poseObj);
        });
    }

    NativeExpressionPoseService.PoseSnapshot savePoseTo(final Path targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        return NativeOwWindowController.onHostThread(OP_SAVE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            if (profile.isV1()) {
                invoke(poseObj, profile.poseSaveToMethod(), targetFile.toFile());
            } else {
                saveV2AssetTo(session.project(), poseObj, profile.poseSaveToMethod(), targetFile, OP_SAVE_POSE_TO);
            }
            return snapshotPose(poseObj);
        });
    }

    NativeExpressionPoseService.ViewerWindowState previewExpression(final String expressionName) {
        requireNonBlank(expressionName, "expressionName");
        return NativeOwWindowController.onHostThread(OP_PREVIEW_EXPRESSION, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object entry = findExpression(session.project(), expressionName);
            dispatchPreviewExpression(session, entry);
            lastPreviewExpression.set(readString(invoke(entry, profile.exprNameGetter())));
            return readWindowState();
        });
    }

    NativeExpressionPoseService.ViewerWindowState syncPosePreview() {
        return NativeOwWindowController.onHostThread(OP_SYNC_POSE_PREVIEW, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            invoke(poseObj, profile.poseSyncMethod());
            return readWindowState();
        });
    }

    private NativeExpressionPoseService.ViewerWindowState readWindowState() {
        final NativeOwWindowController.LiveOwSession session = sessionSupplier.get();
        if (session == null || !session.isOpenWindow()) {
            return NativeExpressionPoseService.ViewerWindowState.closed(true);
        }
        final Object project = session.project();
        if (project == null) {
            return new NativeExpressionPoseService.ViewerWindowState(
                    true, true, session.isActiveWindow(), false, "", "", 0, false);
        }
        final String modelPath = readString(invokeOrNull(project, profile.projectModelPathGetter()));
        final String model3JsonName = OwPreviewDiagnosticsHostProfile.forVersion(profile.version())
                .map(diagProfile -> OwProjectPersistenceSupport.resolveModel3JsonName(
                        project, modelPath, diagProfile.projectModelNameGetter()))
                .orElseGet(() -> OwProjectPersistenceSupport.resolveModel3JsonName(project, modelPath, null));
        final boolean dirty = Boolean.TRUE.equals(invokeOrNull(project, profile.projectDirtyGetter()));
        final List<Object> expressions = resolveExpressions(project);
        final boolean poseLoaded = resolvePose(project) != null;
        return new NativeExpressionPoseService.ViewerWindowState(
                true,
                true,
                session.isActiveWindow(),
                true,
                modelPath,
                lastPreviewExpression.get(),
                expressions.size(),
                poseLoaded,
                model3JsonName,
                dirty);
    }

    private NativeOwWindowController.LiveOwSession requireLoadedProject() {
        return OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, ERR_VIEWER_CLOSED, ERR_NO_PROJECT);
    }

    private List<Object> resolveExpressions(final Object project) {
        final List<Object> result = new ArrayList<>();
        if (profile.isV1()) {
            final Object list = invokeOrNull(project, profile.appProjectExprListGetter());
            if (list instanceof List<?> raw) {
                for (final Object item : raw) {
                    if (item != null) {
                        result.add(item);
                    }
                }
            }
            return result;
        }
        final Object appProject = invokeOrNull(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            return result;
        }
        final Object list = invokeOrNull(appProject, profile.appProjectExprListGetter());
        if (list instanceof List<?> holders) {
            for (final Object holder : holders) {
                if (holder == null) {
                    continue;
                }
                final Object editable = invokeOrNull(holder, profile.exprEntryGetter());
                if (editable != null) {
                    result.add(editable);
                }
            }
        }
        return result;
    }

    private Object findExpressionOrNull(final Object project, final String expressionName) {
        for (final Object entry : resolveExpressions(project)) {
            final String name = readString(invoke(entry, profile.exprNameGetter()));
            if (expressionName.equals(name)) {
                return entry;
            }
        }
        return null;
    }

    private Object findExpression(final Object project, final String expressionName) {
        final Object match = findExpressionOrNull(project, expressionName);
        if (match == null) {
            throw new IllegalArgumentException(ERR_EXPRESSION_NOT_FOUND + expressionName);
        }
        return match;
    }

    private Object requireAppProject(final Object project) {
        final Object appProject = invokeOrNull(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            throw new IllegalStateException(ERR_APP_PROJECT_UNAVAILABLE);
        }
        return appProject;
    }

    private void createV1Expression(final Object project, final String expressionName) {
        final Object expr = lifecycleDriver.newHostInstance(
                profile.exprClass(), project.getClass().getClassLoader());
        invoke(expr, profile.exprSetNameMethod(), expressionName);
        invoke(expr, profile.exprInitMethod(), project);
        invoke(expr, profile.exprSetupMethod());
        final Object rawList = invoke(project, profile.appProjectExprListGetter());
        if (!(rawList instanceof List<?> list)) {
            throw new IllegalStateException("OWData_Project expressions list is unavailable.");
        }
        addElementToHostList(list, expr);
        invokeOrNull(project, profile.projectDirtySetter(), Boolean.TRUE);
    }

    private static void addElementToHostList(final List<?> list, final Object element) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(List.class, "add", Object.class), list, element);
        } catch (InvocationTargetException invocationFailure) {
            final Throwable cause = invocationFailure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to append expression to OWData_Project list.", cause);
        } catch (ReflectiveOperationException reflectionFailure) {
            throw new IllegalStateException("Failed to append expression to OWData_Project list.", reflectionFailure);
        }
    }

    private void importV1Expression(
            final NativeOwWindowController.LiveOwSession session, final String expressionName, final File file) {
        if (session.uiModel() == null) {
            throw new IllegalStateException("OWViewer UI model is unavailable for expression import.");
        }
        final int beforeCount = resolveExpressions(session.project()).size();
        final File baseDir = file.getParentFile() != null ? file.getParentFile() : new File(".");
        invokeDeclared(session.uiModel(), profile.exprImportMethod(), baseDir, file.getName());
        final List<Object> after = resolveExpressions(session.project());
        if (findExpressionOrNull(session.project(), expressionName) == null && after.size() > beforeCount) {
            final Object imported = after.get(after.size() - 1);
            invokeOrNull(imported, profile.exprSetNameMethod(), expressionName);
        }
        invokeOrNull(session.project(), profile.projectDirtySetter(), Boolean.TRUE);
    }

    private void createV1Pose(final Object project) {
        final Object pose = lifecycleDriver.newHostInstance(
                profile.poseClass(), project.getClass().getClassLoader());
        invoke(pose, profile.poseInitMethod(), project);
        invoke(pose, profile.poseSetupMethod());
        invoke(project, profile.poseSetMethod(), pose);
        invokeOrNull(project, profile.projectDirtySetter(), Boolean.TRUE);
    }

    private void importV1Pose(final NativeOwWindowController.LiveOwSession session, final File file) {
        if (session.uiModel() == null) {
            throw new IllegalStateException("OWViewer UI model is unavailable for pose import.");
        }
        final File baseDir = file.getParentFile() != null ? file.getParentFile() : new File(".");
        invokeDeclared(session.uiModel(), profile.poseImportMethod(), baseDir, file.getName());
        invokeOrNull(session.project(), profile.projectDirtySetter(), Boolean.TRUE);
    }

    private static String normalizeAssetFileName(
            final String fileName, final String fallbackBase, final String requiredSuffix) {
        final String raw = (fileName == null || fileName.isBlank()) ? fallbackBase.trim() : fileName.trim();
        return ensureSuffix(raw, requiredSuffix);
    }

    private static String ensureSuffix(final String name, final String requiredSuffix) {
        if (name.toLowerCase(Locale.ROOT).endsWith(requiredSuffix)) {
            return name;
        }
        return name + requiredSuffix;
    }

    private static Object instantiateHostClass(final String className, final ClassLoader fallbackLoader) {
        final ClassLoader loader = fallbackLoader != null ? fallbackLoader : HOST_CLASS_LOADER.get();
        try {
            return OwViewerSessionKernel.newInstanceZeroArg(HostClassCache.load(loader, className, false));
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("Failed to instantiate host class: " + className, missing);
        }
    }

    private static Object loadV2AssetIoReader(
            final OwExpressionPoseHostProfile profile, final ClassLoader fallbackLoader) {
        try {
            final ClassLoader loader = fallbackLoader != null ? fallbackLoader : HOST_CLASS_LOADER.get();
            final Class<?> providerType = HostClassCache.load(loader, profile.assetIoProviderClass(), false);
            final Field providerField = HostHandleBinder.publicField(providerType, profile.assetIoProviderField());
            final Object provider = providerField.get(null);
            if (provider == null) {
                throw new IllegalStateException("OW v2 asset I/O provider singleton is null.");
            }
            return invoke(provider, profile.assetIoReaderMethod());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                    "Failed to resolve OW v2 asset I/O reader from " + profile.assetIoProviderClass(), failure);
        }
    }

    private Object resolvePose(final Object project) {
        if (profile.isV1()) {
            return invokeOrNull(project, profile.appProjectPoseHolderGetter());
        }
        final Object appProject = invokeOrNull(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            return null;
        }
        final Object holder = invokeOrNull(appProject, profile.appProjectPoseHolderGetter());
        if (holder == null) {
            return null;
        }
        return invokeOrNull(holder, profile.poseHolderEntryGetter());
    }

    private Object requirePose(final Object project) {
        final Object poseObj = resolvePose(project);
        if (poseObj == null) {
            throw new IllegalStateException(ERR_POSE_NOT_LOADED);
        }
        return poseObj;
    }

    private NativeExpressionPoseService.ExpressionSnapshot snapshotExpression(final Object entry) {
        final String name = readString(invoke(entry, profile.exprNameGetter()));
        final Object rawFile = invokeOrNull(entry, profile.exprFileGetter());
        final String filePath = rawFile instanceof File file ? file.getPath() : "";
        final Integer fadeInMs = readInteger(invokeOrNull(entry, profile.exprFadeInGetter()));
        final Integer fadeOutMs = readInteger(invokeOrNull(entry, profile.exprFadeOutGetter()));
        final boolean dirty = readBoolean(invokeOrNull(entry, profile.exprDirtyGetter()), false);
        final List<NativeExpressionPoseService.ExpressionParameterSnapshot> params =
                profile.isV1() ? readV1ExpressionParameters(entry) : readV2ExpressionParameters(entry);
        return new NativeExpressionPoseService.ExpressionSnapshot(name, filePath, fadeInMs, fadeOutMs, dirty, params);
    }

    private List<NativeExpressionPoseService.ExpressionParameterSnapshot> readV1ExpressionParameters(
            final Object entry) {
        final List<NativeExpressionPoseService.ExpressionParameterSnapshot> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        appendV1Params(invokeOrNull(entry, V1_ACTIVE_PARAMS_GETTER), true, seen, result);
        appendV1Params(invokeOrNull(entry, V1_INACTIVE_PARAMS_GETTER), false, seen, result);
        return result;
    }

    private void appendV1Params(
            final Object rawList,
            final boolean enabled,
            final Set<String> seen,
            final List<NativeExpressionPoseService.ExpressionParameterSnapshot> target) {
        if (!(rawList instanceof List<?> list)) {
            return;
        }
        for (final Object param : list) {
            if (param == null) {
                continue;
            }
            final String id = readString(invoke(param, profile.exprParamIdGetter()));
            if (id.isBlank() || !seen.add(id)) {
                continue;
            }
            final Object rawBlend = invoke(param, profile.exprParamBlendGetter());
            final float value = readFloat(invoke(param, profile.exprParamValueGetter()), 0.0F);
            target.add(new NativeExpressionPoseService.ExpressionParameterSnapshot(
                    id, enabled, toBlendMode(rawBlend), value));
        }
    }

    private List<NativeExpressionPoseService.ExpressionParameterSnapshot> readV2ExpressionParameters(
            final Object entry) {
        final List<NativeExpressionPoseService.ExpressionParameterSnapshot> result = new ArrayList<>();
        final Object sdkWrapper = invokeOrNull(entry, profile.exprSdkWrapperGetter());
        if (sdkWrapper == null) {
            return result;
        }
        final Object rawParams = invokeOrNull(sdkWrapper, profile.sdkWrapperParamsGetter());
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null) {
                continue;
            }
            final String id = readString(invoke(param, profile.exprParamIdGetter()));
            if (id.isBlank()) {
                continue;
            }
            final boolean enabled = readBoolean(invoke(entry, profile.exprIsIncludedParamMethod(), id), true);
            final Object rawBlend = invoke(entry, profile.exprBlendTypeGetter(), id);
            final float value = readFloat(invoke(entry, profile.exprTargetValueGetter(), id), 0.0F);
            result.add(new NativeExpressionPoseService.ExpressionParameterSnapshot(
                    id, enabled, toBlendMode(rawBlend), value));
        }
        return result;
    }

    private void applyV1ExpressionUpdate(
            final Object entry, final NativeExpressionPoseService.ExpressionUpdateRequest request) {
        boolean mutated = false;
        if (request.clearFadeInMs()) {
            invokeNullable(entry, profile.exprFadeInSetter(), Integer.class, null);
            mutated = true;
        } else if (request.fadeInMs() != null) {
            invoke(entry, profile.exprFadeInSetter(), request.fadeInMs());
            mutated = true;
        }
        if (request.clearFadeOutMs()) {
            invokeNullable(entry, profile.exprFadeOutSetter(), Integer.class, null);
            mutated = true;
        } else if (request.fadeOutMs() != null) {
            invoke(entry, profile.exprFadeOutSetter(), request.fadeOutMs());
            mutated = true;
        }
        if (!request.parameters().isEmpty()) {
            final Map<String, Object> paramsById = new LinkedHashMap<>();
            indexV1Params(invokeOrNull(entry, V1_ACTIVE_PARAMS_GETTER), paramsById);
            indexV1Params(invokeOrNull(entry, V1_INACTIVE_PARAMS_GETTER), paramsById);
            for (final NativeExpressionPoseService.ExpressionParameterUpdate update : request.parameters()) {
                final Object param = paramsById.get(update.parameterId());
                if (param == null) {
                    throw new IllegalArgumentException(ERR_PARAM_NOT_FOUND + update.parameterId());
                }
                if (update.enabled() != null) {
                    invoke(
                            entry,
                            update.enabled().booleanValue()
                                    ? profile.exprIncludeParamMethod()
                                    : profile.exprExcludeParamMethod(),
                            param);
                    mutated = true;
                }
                if (update.blendMode() != null) {
                    final Object hostEnum = resolveHostBlendEnum(param, update.blendMode());
                    invoke(param, profile.exprParamBlendSetter(), hostEnum);
                    mutated = true;
                }
                if (update.value() != null) {
                    invoke(param, profile.exprParamValueSetter(), update.value());
                    mutated = true;
                }
            }
        }
        if (mutated) {
            invokeOrNull(entry, V1_SET_DIRTY, Boolean.TRUE);
        }
    }

    private void indexV1Params(final Object rawList, final Map<String, Object> target) {
        if (!(rawList instanceof List<?> list)) {
            return;
        }
        for (final Object param : list) {
            if (param == null) {
                continue;
            }
            final String id = readString(invoke(param, profile.exprParamIdGetter()));
            if (!id.isBlank()) {
                target.putIfAbsent(id, param);
            }
        }
    }

    private void applyV2ExpressionUpdate(
            final Object entry, final NativeExpressionPoseService.ExpressionUpdateRequest request) {
        if (request.clearFadeInMs()) {
            invokeNullable(entry, profile.exprFadeInSetter(), Integer.class, null);
        } else if (request.fadeInMs() != null) {
            invoke(entry, profile.exprFadeInSetter(), request.fadeInMs());
        }
        if (request.clearFadeOutMs()) {
            invokeNullable(entry, profile.exprFadeOutSetter(), Integer.class, null);
        } else if (request.fadeOutMs() != null) {
            invoke(entry, profile.exprFadeOutSetter(), request.fadeOutMs());
        }
        for (final NativeExpressionPoseService.ExpressionParameterUpdate update : request.parameters()) {
            final String paramId = update.parameterId();
            if (update.enabled() != null) {
                invoke(
                        entry,
                        update.enabled().booleanValue()
                                ? profile.exprIncludeParamMethod()
                                : profile.exprExcludeParamMethod(),
                        paramId);
            }
            if (update.blendMode() != null) {
                final Object hostEnum =
                        resolveHostBlendEnumFromMethod(entry, profile.exprBlendTypeSetter(), update.blendMode());
                invoke(entry, profile.exprBlendTypeSetter(), paramId, hostEnum);
            }
            if (update.value() != null) {
                invoke(entry, profile.exprTargetValueSetter(), paramId, update.value());
            }
        }
    }

    private NativeExpressionPoseService.PoseSnapshot snapshotPose(final Object poseObj) {
        final Object rawFile = invokeOrNull(poseObj, profile.poseFileGetter());
        final String filePath = rawFile instanceof File file ? file.getPath() : "";
        final Integer fadeInMs = readInteger(invokeOrNull(poseObj, profile.poseFadeInGetter()));
        final boolean dirty = readBoolean(invokeOrNull(poseObj, profile.poseDirtyGetter()), false);
        final boolean enabled = profile.poseEnableGetter() == null
                || readBoolean(invokeOrNull(poseObj, profile.poseEnableGetter()), true);
        final List<NativeExpressionPoseService.PosePartRowSnapshot> rows = new ArrayList<>();
        final Map<Integer, List<NativeExpressionPoseService.PosePartRowSnapshot>> grouped = new TreeMap<>();
        final Object rawRows = invokeOrNull(poseObj, profile.poseRowsGetter());
        if (rawRows instanceof List<?> list) {
            for (final Object row : list) {
                if (row == null) {
                    continue;
                }
                final String partId = readString(invoke(row, profile.poseRowPartIdGetter()));
                if (partId.isBlank()) {
                    continue;
                }
                final Integer groupIndex = readInteger(invokeOrNull(row, profile.poseRowGroupGetter()));
                final String linkPartId = readString(invokeOrNull(row, profile.poseRowLinkGetter()));
                final var snapshotRow =
                        new NativeExpressionPoseService.PosePartRowSnapshot(partId, groupIndex, linkPartId);
                rows.add(snapshotRow);
                if (groupIndex != null) {
                    grouped.computeIfAbsent(groupIndex, ignored -> new ArrayList<>())
                            .add(snapshotRow);
                }
            }
        }
        final List<NativeExpressionPoseService.PoseGroupSnapshot> groups = grouped.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
                .map(entry -> new NativeExpressionPoseService.PoseGroupSnapshot(entry.getKey(), entry.getValue()))
                .toList();
        return new NativeExpressionPoseService.PoseSnapshot(true, enabled, filePath, fadeInMs, dirty, rows, groups);
    }

    private void applyPoseUpdate(final Object poseObj, final NativeExpressionPoseService.PoseUpdateRequest request) {
        if (request.enabled() != null && profile.poseEnableSetter() != null) {
            invoke(poseObj, profile.poseEnableSetter(), request.enabled());
        }
        if (request.fadeInMs() != null) {
            invoke(poseObj, profile.poseFadeInSetter(), request.fadeInMs());
        }
        if (!request.rows().isEmpty()) {
            final Map<String, Object> rowsByPartId = new LinkedHashMap<>();
            final Object rawRows = invokeOrNull(poseObj, profile.poseRowsGetter());
            if (rawRows instanceof List<?> list) {
                for (final Object row : list) {
                    if (row == null) {
                        continue;
                    }
                    final String partId = readString(invoke(row, profile.poseRowPartIdGetter()));
                    if (!partId.isBlank()) {
                        rowsByPartId.put(partId, row);
                    }
                }
            }
            for (final NativeExpressionPoseService.PoseRowUpdate update : request.rows()) {
                final Object row = rowsByPartId.get(update.partId());
                if (row == null) {
                    throw new IllegalArgumentException(ERR_PART_NOT_FOUND + update.partId());
                }
                invokeNullable(row, profile.poseRowGroupSetter(), Integer.class, update.groupIndex());
                final String linkValue = update.linkPartId().isEmpty() ? null : update.linkPartId();
                invokeNullable(row, profile.poseRowLinkSetter(), String.class, linkValue);
            }
        }
    }

    private void dispatchPreviewExpression(final NativeOwWindowController.LiveOwSession session, final Object entry) {
        final String mode = profile.previewExpressionMode();
        if (OwExpressionPoseHostProfile.PREVIEW_CONTROLLER_V2.equals(mode)) {
            final Object controller = session.previewController();
            if (controller == null) {
                throw new IllegalStateException(ERR_PREVIEW_UNAVAILABLE);
            }
            final Object sdkWrapper = invoke(entry, profile.exprSdkWrapperGetter());
            invoke(controller, profile.previewControllerSetExpr(), sdkWrapper);
            return;
        }
        final Object widget = session.previewWidget();
        if (widget == null) {
            throw new IllegalStateException(ERR_PREVIEW_UNAVAILABLE);
        }
        invoke(widget, profile.previewWidgetSetExpr(), entry);
    }

    private NativeExpressionPoseService.BlendMode toBlendMode(final Object rawBlend) {
        if (rawBlend == null) {
            return NativeExpressionPoseService.BlendMode.ADD;
        }
        if (rawBlend instanceof Enum<?> enumValue) {
            return NativeExpressionPoseService.BlendMode.fromExp3Name(enumValue.name());
        }
        return NativeExpressionPoseService.BlendMode.fromExp3Name(String.valueOf(rawBlend));
    }

    private Object resolveHostBlendEnum(final Object param, final NativeExpressionPoseService.BlendMode mode) {
        final Object current = invokeOrNull(param, profile.exprParamBlendGetter());
        if (current != null && current.getClass().isEnum()) {
            return enumConstant(current.getClass(), hostBlendName(mode));
        }
        return resolveHostBlendEnumFromMethod(param, profile.exprParamBlendSetter(), mode);
    }

    private Object resolveHostBlendEnumFromMethod(
            final Object target, final String methodName, final NativeExpressionPoseService.BlendMode mode) {
        final Optional<Class<?>> enumParameterType =
                OwViewerMemberCache.enumParameterType(target.getClass(), methodName);
        if (enumParameterType.isPresent()) {
            return enumConstant(enumParameterType.get(), hostBlendName(mode));
        }
        try {
            final Class<?> enumType =
                    HostClassCache.load(target.getClass().getClassLoader(), profile.blendEnumClass(), false);
            return enumConstant(enumType, hostBlendName(mode));
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("Blend enum class not found: " + profile.blendEnumClass(), missing);
        }
    }

    private String hostBlendName(final NativeExpressionPoseService.BlendMode mode) {
        return switch (mode) {
            case ADD -> profile.blendAddName();
            case MULTIPLY -> profile.blendMultiplyName();
            case OVERWRITE -> profile.blendOverwriteName();
        };
    }

    private static Object enumConstant(final Class<?> enumClass, final String name) {
        final Object[] constants = enumClass.getEnumConstants();
        if (constants != null) {
            for (final Object constant : constants) {
                if (constant instanceof Enum<?> enumValue && enumValue.name().equals(name)) {
                    return enumValue;
                }
            }
        }
        throw new IllegalArgumentException("No enum constant " + enumClass.getName() + "." + name);
    }

    private static Object invoke(final Object target, final String methodName, final Object... args) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.matchingMember(
                        target.getClass(), methodName, OwViewerMemberCache.Match.PUBLIC, args)
                .orElseThrow(() -> new IllegalStateException(
                        "Host method not found: " + target.getClass().getName() + "#" + methodName));
        return invokeResolved(member, target, methodName, args);
    }

    private static void invokeNullable(
            final Object target, final String methodName, final Class<?> argType, final Object argValue) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.nullableSetter(
                        target.getClass(), methodName, argType, argValue == null)
                .orElseThrow(() -> new IllegalStateException("Host method not found: "
                        + target.getClass().getName() + "#" + methodName + "(" + argType.getName() + ")"));
        invokeResolved(member, target, methodName, new Object[] {argValue});
    }

    private static Object invokeStatus(
            final Object target, final String methodName, final String operation, final Object... args) {
        return OwViewerSessionKernel.requireSucceededStatus(invoke(target, methodName, args), operation);
    }

    private void saveV2Asset(
            final Object entry, final String fileGetter, final String saveMethod, final String operation) {
        final Path target = assetPath(entry, fileGetter);
        final OwProjectPersistenceSupport.AssetSaveStamp before = OwProjectPersistenceSupport.captureSaveTarget(target);
        invoke(entry, saveMethod);
        OwProjectPersistenceSupport.requireV2AssetSaved(target, before, operation);
    }

    private void saveV2AssetTo(
            final Object project,
            final Object entry,
            final String saveToMethod,
            final Path targetFile,
            final String operation) {
        final Path target = OwProjectPersistenceSupport.preflightV2SaveTarget(
                project, profile.projectModelPathGetter(), targetFile, operation);
        final OwProjectPersistenceSupport.AssetSaveStamp before = OwProjectPersistenceSupport.captureSaveTarget(target);
        invoke(entry, saveToMethod, target.toFile());
        OwProjectPersistenceSupport.requireV2AssetSaved(target, before, operation);
    }

    private static Path assetPath(final Object entry, final String fileGetter) {
        final Object rawFile = invokeOrNull(entry, fileGetter);
        return rawFile instanceof File file ? file.toPath().toAbsolutePath().normalize() : null;
    }

    private static Object invokeOrNull(final Object target, final String methodName, final Object... args) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        final Optional<OwViewerMemberCache.HostMember> member = OwViewerMemberCache.matchingMember(
                target.getClass(), methodName, OwViewerMemberCache.Match.PUBLIC, args);
        if (member.isEmpty()) {
            return null;
        }
        try {
            return member.get().invoke(target, args);
        } catch (InvocationTargetException ignored) {
            return null;
        }
    }

    private static Object invokeDeclared(final Object target, final String methodName, final Object... args) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.matchingMember(
                        target.getClass(), methodName, OwViewerMemberCache.Match.PUBLIC, args)
                .or(() -> OwViewerMemberCache.matchingMember(
                        target.getClass(), methodName, OwViewerMemberCache.Match.DECLARED, args))
                .orElseThrow(() -> new IllegalStateException(
                        "Host method not found: " + target.getClass().getName() + "#" + methodName));
        return invokeResolved(member, target, methodName, args);
    }

    private static Object invokeResolved(
            final OwViewerMemberCache.HostMember member,
            final Object target,
            final String methodName,
            final Object[] args) {
        try {
            return member.invoke(target, args);
        } catch (InvocationTargetException invocationFailure) {
            final Throwable cause = invocationFailure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Host method invocation failed: " + methodName, cause);
        }
    }

    private static String readString(final Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Integer readInteger(final Object value) {
        return value instanceof Number n ? Integer.valueOf(n.intValue()) : null;
    }

    private static float readFloat(final Object value, final float fallback) {
        return value instanceof Number n ? n.floatValue() : fallback;
    }

    private static boolean readBoolean(final Object value, final boolean fallback) {
        return value instanceof Boolean b ? b.booleanValue() : fallback;
    }

    private static void requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank.");
        }
    }

    private static final class BoundService implements NativeExpressionPoseService {

        private final NativeExpressionPoseBridge bridge;

        private BoundService(final NativeExpressionPoseBridge bridge) {
            this.bridge = bridge;
        }

        @Override
        public ViewerWindowState windowState() {
            return bridge.windowState();
        }

        @Override
        public ViewerWindowState openWindow() {
            return bridge.openWindow();
        }

        @Override
        public ViewerWindowState closeWindow() {
            return bridge.closeWindow();
        }

        @Override
        public ViewerWindowState openProject(final Path model3JsonFile) {
            return bridge.openProject(model3JsonFile);
        }

        @Override
        public ViewerWindowState saveProject() {
            return bridge.saveProject();
        }

        @Override
        public ViewerWindowState saveProjectAs(final Path targetFile) {
            return bridge.saveProjectAs(targetFile);
        }

        @Override
        public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
            return bridge.createExpression(expressionName, fileName);
        }

        @Override
        public ExpressionSnapshot importExpression(final String expressionName, final Path sourceFile) {
            return bridge.importExpression(expressionName, sourceFile);
        }

        @Override
        public ViewerWindowState deleteExpression(final String expressionName) {
            return bridge.deleteExpression(expressionName);
        }

        @Override
        public PoseSnapshot createPose(final String fileName) {
            return bridge.createPose(fileName);
        }

        @Override
        public PoseSnapshot importPose(final Path sourceFile) {
            return bridge.importPose(sourceFile);
        }

        @Override
        public ViewerWindowState deletePose() {
            return bridge.deletePose();
        }

        @Override
        public List<ExpressionSnapshot> listExpressions() {
            return bridge.listExpressions();
        }

        @Override
        public ExpressionSnapshot expression(final String expressionName) {
            return bridge.expression(expressionName);
        }

        @Override
        public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
            return bridge.updateExpression(request);
        }

        @Override
        public ExpressionSnapshot saveExpression(final String expressionName) {
            return bridge.saveExpression(expressionName);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(final String expressionName, final Path targetFile) {
            return bridge.saveExpressionTo(expressionName, targetFile);
        }

        @Override
        public PoseSnapshot pose() {
            return bridge.pose();
        }

        @Override
        public PoseSnapshot updatePose(final PoseUpdateRequest request) {
            return bridge.updatePose(request);
        }

        @Override
        public PoseSnapshot savePose() {
            return bridge.savePose();
        }

        @Override
        public PoseSnapshot savePoseTo(final Path targetFile) {
            return bridge.savePoseTo(targetFile);
        }

        @Override
        public ViewerWindowState previewExpression(final String expressionName) {
            return bridge.previewExpression(expressionName);
        }

        @Override
        public ViewerWindowState syncPosePreview() {
            return bridge.syncPosePreview();
        }
    }

    private static final class LiveDelegatingService implements NativeExpressionPoseService {

        /**
         * Last resolved bridge: reusing it stops steady-state service calls from re-allocating the
         * bridge and re-resolving the host profile while the admitted version and loader hold.
         */
        private volatile ResolvedBridge resolvedBridge;

        private NativeExpressionPoseBridge resolveBridgeOrNull() {
            final String version = ACTIVE_HOST_VERSION.get();
            final ClassLoader loader = HOST_CLASS_LOADER.get();
            if (version == null || version.isBlank() || loader == null) {
                return null;
            }
            final ResolvedBridge cached = resolvedBridge;
            if (cached != null && cached.matches(version, loader)) {
                return cached.bridge();
            }
            final NativeExpressionPoseBridge bridge = OwExpressionPoseHostProfile.forVersion(version)
                    .map(profile -> new NativeExpressionPoseBridge(
                            profile, () -> NativeOwWindowController.findLiveSession(profile, loader)))
                    .orElse(null);
            if (bridge != null) {
                resolvedBridge = new ResolvedBridge(version, loader, bridge);
            }
            return bridge;
        }

        /**
         * Bridge bound to one admitted host version and host class loader pair.
         *
         * @param version admitted reviewed Cubism Editor version
         * @param loader host Cubism class loader
         * @param bridge live bridge bound to that pair
         */
        private record ResolvedBridge(String version, ClassLoader loader, NativeExpressionPoseBridge bridge) {

            private boolean matches(final String candidateVersion, final ClassLoader candidateLoader) {
                return version.equals(candidateVersion) && loader == candidateLoader;
            }
        }

        private NativeExpressionPoseBridge requireBridge() {
            final NativeExpressionPoseBridge bridge = resolveBridgeOrNull();
            if (bridge == null) {
                throw new UnsupportedOperationException("Native Expression & Pose service is unavailable.");
            }
            return bridge;
        }

        @Override
        public ViewerWindowState windowState() {
            final NativeExpressionPoseBridge bridge = resolveBridgeOrNull();
            return bridge == null ? ViewerWindowState.closed(false) : bridge.windowState();
        }

        @Override
        public ViewerWindowState openWindow() {
            return requireBridge().openWindow();
        }

        @Override
        public ViewerWindowState closeWindow() {
            return requireBridge().closeWindow();
        }

        @Override
        public ViewerWindowState openProject(final Path model3JsonFile) {
            return requireBridge().openProject(model3JsonFile);
        }

        @Override
        public ViewerWindowState saveProject() {
            return requireBridge().saveProject();
        }

        @Override
        public ViewerWindowState saveProjectAs(final Path targetFile) {
            return requireBridge().saveProjectAs(targetFile);
        }

        @Override
        public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
            return requireBridge().createExpression(expressionName, fileName);
        }

        @Override
        public ExpressionSnapshot importExpression(final String expressionName, final Path sourceFile) {
            return requireBridge().importExpression(expressionName, sourceFile);
        }

        @Override
        public ViewerWindowState deleteExpression(final String expressionName) {
            return requireBridge().deleteExpression(expressionName);
        }

        @Override
        public PoseSnapshot createPose(final String fileName) {
            return requireBridge().createPose(fileName);
        }

        @Override
        public PoseSnapshot importPose(final Path sourceFile) {
            return requireBridge().importPose(sourceFile);
        }

        @Override
        public ViewerWindowState deletePose() {
            return requireBridge().deletePose();
        }

        @Override
        public List<ExpressionSnapshot> listExpressions() {
            return requireBridge().listExpressions();
        }

        @Override
        public ExpressionSnapshot expression(final String expressionName) {
            return requireBridge().expression(expressionName);
        }

        @Override
        public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
            return requireBridge().updateExpression(request);
        }

        @Override
        public ExpressionSnapshot saveExpression(final String expressionName) {
            return requireBridge().saveExpression(expressionName);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(final String expressionName, final Path targetFile) {
            return requireBridge().saveExpressionTo(expressionName, targetFile);
        }

        @Override
        public PoseSnapshot pose() {
            return requireBridge().pose();
        }

        @Override
        public PoseSnapshot updatePose(final PoseUpdateRequest request) {
            return requireBridge().updatePose(request);
        }

        @Override
        public PoseSnapshot savePose() {
            return requireBridge().savePose();
        }

        @Override
        public PoseSnapshot savePoseTo(final Path targetFile) {
            return requireBridge().savePoseTo(targetFile);
        }

        @Override
        public ViewerWindowState previewExpression(final String expressionName) {
            return requireBridge().previewExpression(expressionName);
        }

        @Override
        public ViewerWindowState syncPosePreview() {
            return requireBridge().syncPosePreview();
        }
    }
}
