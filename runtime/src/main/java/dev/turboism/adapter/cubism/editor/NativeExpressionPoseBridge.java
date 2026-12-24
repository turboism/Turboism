package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private static final String OP_LIST_EXPRESSIONS = "List native OW expressions";
    private static final String OP_READ_EXPRESSION = "Read native OW expression";
    private static final String OP_UPDATE_EXPRESSION = "Update native OW expression";
    private static final String OP_SAVE_EXPRESSION = "Save native OW expression";
    private static final String OP_READ_POSE = "Read native OW pose";
    private static final String OP_UPDATE_POSE = "Update native OW pose";
    private static final String OP_SAVE_POSE = "Save native OW pose";
    private static final String OP_PREVIEW_EXPRESSION = "Preview native OW expression";
    private static final String OP_SYNC_POSE_PREVIEW = "Sync native OW pose preview";

    private static final String ERR_VIEWER_CLOSED =
            "Cubism Original Workflow Viewer (OWViewer) is not open. Open OWViewer with a loaded project first.";
    private static final String ERR_NO_PROJECT =
            "No Original Workflow project (OWData_Project) is currently loaded in OWViewer.";
    private static final String ERR_EXPRESSION_NOT_FOUND = "Expression not found in active OW project: ";
    private static final String ERR_POSE_NOT_LOADED = "No pose asset is currently loaded in the active OW project.";
    private static final String ERR_PARAM_NOT_FOUND = "Expression parameter not found: ";
    private static final String ERR_PART_NOT_FOUND = "Pose part row not found: ";
    private static final String ERR_PREVIEW_UNAVAILABLE = "OWPreviewWidget or preview controller is unavailable.";

    private static final String V1_ACTIVE_PARAMS_GETTER = "getActiveExprParams";
    private static final String V1_INACTIVE_PARAMS_GETTER = "getInActiveExprParams";
    private static final String V1_SET_DIRTY = "setDirty";

    private static final AtomicReference<String> ACTIVE_HOST_VERSION = new AtomicReference<>();
    private static final AtomicReference<ClassLoader> HOST_CLASS_LOADER = new AtomicReference<>();

    private final OwExpressionPoseHostProfile profile;
    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final AtomicReference<String> lastPreviewExpression = new AtomicReference<>("");

    NativeExpressionPoseBridge(
            final OwExpressionPoseHostProfile profile,
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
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

    NativeExpressionPoseService asService() {
        return new BoundService(this);
    }

    NativeExpressionPoseService.ViewerWindowState windowState() {
        return NativeOwWindowController.onHostThread(OP_WINDOW_STATE, this::readWindowState);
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
            invoke(entry, profile.exprSaveMethod());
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
            invoke(entry, profile.exprSaveToMethod(), targetFile.toFile());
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
            invoke(poseObj, profile.poseSaveMethod());
            return snapshotPose(poseObj);
        });
    }

    NativeExpressionPoseService.PoseSnapshot savePoseTo(final Path targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        return NativeOwWindowController.onHostThread(OP_SAVE_POSE, () -> {
            final NativeOwWindowController.LiveOwSession session = requireLoadedProject();
            final Object poseObj = requirePose(session.project());
            invoke(poseObj, profile.poseSaveToMethod(), targetFile.toFile());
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
                poseLoaded);
    }

    private NativeOwWindowController.LiveOwSession requireLoadedProject() {
        final NativeOwWindowController.LiveOwSession session = sessionSupplier.get();
        if (session == null || !session.isOpenWindow()) {
            throw new IllegalStateException(ERR_VIEWER_CLOSED);
        }
        if (session.project() == null) {
            throw new IllegalStateException(ERR_NO_PROJECT);
        }
        return session;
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

    private Object findExpression(final Object project, final String expressionName) {
        for (final Object entry : resolveExpressions(project)) {
            final String name = readString(invoke(entry, profile.exprNameGetter()));
            if (expressionName.equals(name)) {
                return entry;
            }
        }
        throw new IllegalArgumentException(ERR_EXPRESSION_NOT_FOUND + expressionName);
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
        for (final Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            for (final Class<?> paramType : method.getParameterTypes()) {
                if (paramType.isEnum()) {
                    return enumConstant(paramType, hostBlendName(mode));
                }
            }
        }
        try {
            final Class<?> enumType = Class.forName(
                    profile.blendEnumClass(), false, target.getClass().getClassLoader());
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
        final Method match = findMethod(target.getClass(), methodName, args);
        if (match == null) {
            throw new IllegalStateException(
                    "Host method not found: " + target.getClass().getName() + "#" + methodName);
        }
        try {
            return match.invoke(target, args);
        } catch (InvocationTargetException invocationFailure) {
            final Throwable cause = invocationFailure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Host method invocation failed: " + methodName, cause);
        } catch (IllegalAccessException accessFailure) {
            throw new IllegalStateException("Host method inaccessible: " + methodName, accessFailure);
        }
    }

    private static void invokeNullable(
            final Object target, final String methodName, final Class<?> argType, final Object argValue) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        for (final Method method : target.getClass().getMethods()) {
            if (method.getName().equals(methodName)
                    && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isAssignableFrom(argType)) {
                try {
                    method.invoke(target, argValue);
                    return;
                } catch (InvocationTargetException invocationFailure) {
                    final Throwable cause = invocationFailure.getCause();
                    if (cause instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException("Host method invocation failed: " + methodName, cause);
                } catch (IllegalAccessException accessFailure) {
                    throw new IllegalStateException("Host method inaccessible: " + methodName, accessFailure);
                }
            }
        }
        throw new IllegalStateException("Host method not found: "
                + target.getClass().getName() + "#" + methodName + "(" + argType.getName() + ")");
    }

    private static Object invokeOrNull(final Object target, final String methodName, final Object... args) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        final Method match = findMethod(target.getClass(), methodName, args);
        if (match == null) {
            return null;
        }
        try {
            return match.invoke(target, args);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Method findMethod(final Class<?> type, final String name, final Object[] args) {
        for (final Method method : type.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) {
                continue;
            }
            final Class<?>[] params = method.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < args.length; i++) {
                if (!isAssignable(params[i], args[i])) {
                    compatible = false;
                    break;
                }
            }
            if (compatible) {
                return method;
            }
        }
        return null;
    }

    private static boolean isAssignable(final Class<?> paramType, final Object arg) {
        if (arg == null) {
            return !paramType.isPrimitive();
        }
        if (paramType.isInstance(arg)) {
            return true;
        }
        if (paramType == int.class && arg instanceof Integer) {
            return true;
        }
        if (paramType == float.class && arg instanceof Float) {
            return true;
        }
        if (paramType == boolean.class && arg instanceof Boolean) {
            return true;
        }
        return paramType == long.class && arg instanceof Long;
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

        private NativeExpressionPoseBridge resolveBridgeOrNull() {
            final String version = ACTIVE_HOST_VERSION.get();
            final ClassLoader loader = HOST_CLASS_LOADER.get();
            if (version == null || version.isBlank() || loader == null) {
                return null;
            }
            return OwExpressionPoseHostProfile.forVersion(version)
                    .map(profile -> new NativeExpressionPoseBridge(
                            profile, () -> NativeOwWindowController.findLiveSession(profile, loader)))
                    .orElse(null);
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
