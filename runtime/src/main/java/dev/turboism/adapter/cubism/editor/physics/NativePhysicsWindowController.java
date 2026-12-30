package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.getField;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readBoolean;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.ui.context.PhysicsTableContextMenuHook;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowEvent;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

/**
 * Reads and mutates the live Cubism Physics Simulator surface for
 * {@link NativePhysicsSimulatorBridge}.
 *
 * <p>Cursor tracking, parameter defaults, calculation FPS, and the model-scoped flags work without
 * an open window. Toolbar, preview, playback, and playlist controls require an open window and fail
 * closed when it is absent.</p>
 *
 * <p>{@code ViewerUI_Main} sets {@code APPLICATION_MODAL} on its dialog, so opening it from the
 * event dispatch thread would block that thread until the window closes. {@link #openWindow()}
 * therefore posts the open request and reports the window state observed at return time.</p>
 */
final class NativePhysicsWindowController {

    private static final String VIEWER_CLASS = "com.live2d.cubism.doc.modeling.ui.viewer.ViewerUI_Main";

    private static final String VIEWER_MAIN_PANEL_CLASS = VIEWER_CLASS + "$MainPanel";
    private static final String VIEWER_MAIN_PANEL_OWNER_FIELD = "this$0";
    private static final String PREVIEW_PANEL_OWNER_FIELD = "this$0";
    private static final String VIEWER_PANEL_MAIN_GETTER = hostSymbol("viewerPanelMainGetter");
    private static final String VIEWER_DIALOG_WRAPPER_GETTER = hostSymbol("viewerDialogWrapperGetter");
    private static final String DIALOG_WINDOW_WRAPPER_GETTER = hostSymbol("dialogWindowWrapperGetter");
    private static final String WINDOW_SWING_GETTER = hostSymbol("cFrame.getJWindow");
    private static final String COMPONENT_SWING_GETTER = hostSymbol("cWidget.getJComponent");
    private static final String VIEWER_PANEL_GETTER = hostSymbol("viewerPanelGetter");
    private static final String VIEWER_PANEL_MODEL_DRAW_GETTER = hostSymbol("viewerPanelModelDrawGetter");
    private static final String VIEWER_PANEL_TABS_GETTER = hostSymbol("viewerPanelTabsGetter");
    private static final String VIEWER_PANEL_PHYSICS_GETTER = hostSymbol("viewerPanelPhysicsGetter");
    private static final String VIEWER_PHYSICS_GROUP_REFRESH_FIELD = hostSymbol("viewerPhysicsGroupRefreshField");
    private static final String VIEWER_PHYSICS_REFRESH_TABLES_METHOD = hostSymbol("viewerPhysicsRefreshTablesMethod");
    private static final String VIEWER_PHYSICS_OUTPUT_PANEL_FIELD = hostSymbol("viewerPhysicsOutputPanelField");
    private static final String VIEWER_PHYSICS_PENDULUM_PANEL_FIELD = hostSymbol("viewerPhysicsPendulumPanelField");
    private static final String VIEWER_PHYSICS_PENDULUM_TABLE_PANEL_FIELD =
            hostSymbol("viewerPhysicsPendulumTablePanelField");
    private static final String VIEWER_PHYSICS_TABLE_FIELD = hostSymbol("viewerPhysicsTableField");
    private static final String KOTLIN_FUNCTION_INVOKE = "invoke";
    private static final String DIAGNOSTIC_COMPONENT = "physics-window";
    private static final String REFRESH_PANEL_FAILED_MESSAGE = "Live physics panel refresh failed safely";
    private static final String ATTACH_CONTEXT_MENU_FAILED_MESSAGE =
            "Physics table context-menu hook attachment failed safely";
    private static final String VIEWER_STATE_GETTER = hostSymbol("viewerStateGetter");
    private static final String VIEWER_FPS_COMBO_FIELD = hostSymbol("viewerFpsComboField");
    private static final String VIEWER_MOTION_MANAGER_GETTER = hostSymbol("viewerMotionManagerGetter");
    private static final String VIEWER_PREVIEW_MODE_FIELD = hostSymbol("viewerPreviewModeField");
    private static final String VIEWER_PREVIEW_ZOOM_FIELD = hostSymbol("viewerPreviewZoomField");
    private static final String VIEWER_DIALOGS_GETTER = hostSymbol("viewerDialogsGetter");
    private static final String MOTION_MANAGER_SHUFFLE_GETTER = hostSymbol("motionManagerShuffleGetter");
    private static final String SHUFFLE_STATE_READ = hostSymbol("shuffleStateRead");
    private static final String SHUFFLE_STATE_WRITE = hostSymbol("shuffleStateWrite");
    private static final String FPS_COMBO_ITEMS = "getItems";
    private static final String FPS_COMBO_SELECTED_INDEX = "setSelectedIndex";
    private static final String COMBO_SELECTED_INDEX_READ = "getSelectedIndex";

    private static final String FLAG_PHYSICS_GETTER = hostSymbol("flagPhysicsGetter");
    private static final String FLAG_PHYSICS_SETTER = hostSymbol("flagPhysicsSetter");
    private static final String FLAG_PLAYING_GETTER = hostSymbol("flagPlayingGetter");
    private static final String FLAG_CURSOR_GETTER = hostSymbol("flagCursorGetter");
    private static final String FLAG_CURSOR_SETTER = hostSymbol("flagCursorSetter");
    private static final String FLAG_AUTO_BLINK_GETTER = hostSymbol("flagAutoBlinkGetter");
    private static final String FLAG_AUTO_BLINK_SETTER = hostSymbol("flagAutoBlinkSetter");
    private static final String FLAG_BREATH_GETTER = hostSymbol("flagBreathGetter");
    private static final String FLAG_BREATH_SETTER = hostSymbol("flagBreathSetter");
    private static final String FLAG_PHYSICS_LOG_GETTER = hostSymbol("flagPhysicsLogGetter");
    private static final String FLAG_PHYSICS_LOG_SETTER = hostSymbol("flagPhysicsLogSetter");
    private static final String FLAG_LOOP_GETTER = hostSymbol("flagLoopGetter");
    private static final String FLAG_LOOP_SETTER = hostSymbol("flagLoopSetter");

    private static final String ANGLE_INTERPOLATION_CLASS = hostSymbol("angleInterpolationClass");
    private static final String ANGLE_INTERPOLATION_COMPANION_FIELD = hostSymbol("angleInterpolationCompanionField");
    private static final String ANGLE_INTERPOLATION_READ = hostSymbol("angleInterpolationRead");
    private static final String ANGLE_INTERPOLATION_WRITE = hostSymbol("angleInterpolationWrite");

    private static final String HIT_AREA_READ = "isHitAreaVisible";
    private static final String HIT_AREA_WRITE = "setHitAreaVisible";
    private static final String TABS_SWING_GETTER = "getJTabbedPane";
    private static final String TAB_SELECTED_INDEX_READ = "getSelectedIndex";
    private static final String TAB_SELECTED_INDEX_WRITE = "setSelectedIndex";

    private static final String MODEL_VIEWER_SETTING_GETTER = "getModelViewerSetting";
    private static final String TRACK_CURSOR_LIST_GETTER = "getTrackCursorSettingList";
    private static final String TRACK_CURSOR_WEIGHT_SETTER = "setWeight";
    private static final String TRACK_CURSOR_GUID_GETTER = "getGuid";
    private static final String TRACK_CURSOR_VALUE_GETTER = "getValue";
    private static final String TRACK_CURSOR_WEIGHT_GETTER = "getWeight";
    private static final String TRACK_CURSOR_CLASS = "com.live2d.cubism.doc.modeling.ui.viewer.TrackCursorSetting";
    private static final String TRACK_CURSOR_TYPE_CLASS =
            "com.live2d.cubism.doc.modeling.ui.viewer.TrackCursorSettingItemType";

    private static final String DEFAULT_VALUE_GETTER = "getDefaultValue";
    private static final String VALUE_SETTER = "setValue";
    private static final String UPDATE_MODEL_INSTANCES = "updateModelInstances";
    private static final String REPAINT_CANVAS = hostSymbol("modelingGuide.repaintMethod");
    private static final String COMPLETE_PACK_GETTER = "getCompletePack";

    private static final String SELECTED_PHYSICS_SETTING_GETTER = "getSelectedPhysicsSetting";
    private static final String SELECTED_PHYSICS_SETTING_SETTER = "setSelectedPhysicsSetting";
    private static final String GROUP_GUID_GETTER = "getGuid";
    private static final String GUID_UUID_GETTER = hostSymbol("guid.getUuidString");

    private static final String EDIT_MODE_MODELING_GETTER = "getEditMode_modeling";
    private static final String UNDO_MANAGER_GETTER = "getUndoManager";
    private static final String UNDO_ACTION = "undo";
    private static final String REDO_ACTION = "redo";
    private static final String OUTPUT_ROWS_COPY = hostSymbol("outputRowsCopy");
    private static final String OUTPUT_ROWS_PASTE = hostSymbol("outputRowsPaste");

    private static final String CONFIG_CLASS = "com.live2d.util.UUConfig";
    private static final String CONFIG_SINGLETON_FIELD =
            hostSymbol("nativePhysicsWindowController.configSingletonField");
    private static final String CONFIG_READ = hostSymbol("nativePhysicsWindowController.configRead");
    private static final String AUTO_UPDATE_MAX_OUTPUT_CONFIG_KEY =
            "ViewerPhysicsUI.checkBtnAutoUpdateOutput.isSelected";
    private static final String OUTPUT_SETTINGS_DIALOG_CLASS_SYMBOL = "outputSettingsDialogClassSuffix";
    private static final String OUTPUT_SETTINGS_CHECKBOX_GETTER = hostSymbol("outputSettingsCheckboxGetter");
    private static final String CHECKBOX_SELECTED_SETTER = "setSelected";

    private static final String VIEWER_FADE_TYPE_GETTER = hostSymbol("viewerFadeTypeGetter");
    private static final String VIEWER_FADE_DURATION_GETTER = hostSymbol("viewerFadeDurationGetter");
    private static final String VIEWER_INTERVAL_GETTER = hostSymbol("viewerIntervalGetter");
    private static final String SLIDABLE_VALUE_READ = "getValue";
    private static final String SLIDABLE_VALUE_WRITE = "setValue";
    private static final String OP_REPLACE_CURSOR = "cubism.model.physics.replace-cursor-tracking";
    private static final String LABEL_REPLACE_CURSOR = "Turboism: Replace Physics Cursor Tracking";
    private static final float CURSOR_WEIGHT_TOLERANCE = 1.0E-5F;
    private static final String APP_CONTROLLER_CLASS_SYMBOL = "nativePhysicsWindowController.appControllerClass";
    private static final String APP_CONTROLLER_SINGLETON_FIELD_SYMBOL =
            "nativePhysicsWindowController.appControllerSingletonField";
    private static final String OPEN_SIMULATOR = hostSymbol("openSimulator");

    private static final String AXIS_X = "X";
    private static final String AXIS_Y = "Y";
    private static final String AXIS_X_REVERSED = "X_R";
    private static final String AXIS_Y_REVERSED = "Y_R";
    private static final String AXIS_NONE = "NONE";
    private static final int TAB_INDEX_PHYSICS = 0;
    private static final int TAB_INDEX_PLAYLIST = 1;
    private static final int PREVIEW_MODE_A_INDEX = 0;
    private static final int PREVIEW_MODE_B_INDEX = 1;
    private static final int PREVIEW_MODE_POSE_ADJUST_INDEX = 2;
    private static final float NEUTRAL_ZOOM = 1.0F;
    private static final int FADE_INDEX_NONE = 0;
    private static final int FADE_INDEX_LINEAR = 1;
    private static final int FADE_INDEX_EASE = 2;
    private static final int DEFAULT_FADE_DURATION_MILLIS = 1000;
    private static final int DEFAULT_INTERVAL_MILLIS = 0;
    private static final long OPEN_WAIT_TIMEOUT_MILLIS = 5000L;

    private static final String OPERATION_CURSOR = "Read physics cursor tracking";
    private static final String OPERATION_REPLACE_CURSOR = "Replace physics cursor tracking";
    private static final String OPERATION_RESET_PARAMETERS = "Reset model parameters";
    private static final String OPERATION_WINDOW_STATE = "Read physics simulator window";
    private static final String OPERATION_OPEN_WINDOW = "Open physics simulator window";
    private static final String OPERATION_CLOSE_WINDOW = "Close physics simulator window";
    private static final String OPERATION_CONFIGURE_WINDOW = "Configure physics simulator window";
    private static final String ERR_WINDOW_CLOSED = "The Physics Simulator window is not open.";
    private static final String ERR_UNKNOWN_PARAMETER = "The requested parameter does not exist.";
    private static final String ERR_PLAYLIST_MISSING = "The requested playlist or scene group does not exist.";
    private static final String ERR_UNSUPPORTED_ACTION = "The host does not expose this physics window action.";

    private static final CopyOnWriteArrayList<RegisteredViewer> REGISTERED_VIEWERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> OPEN_WAITERS = new CopyOnWriteArrayList<>();

    private NativePhysicsWindowController() {}

    /** Tracks a freshly constructed simulator preview panel so the live dialog is discoverable. */
    static void registerPreviewPanel(final Object previewPanel) {
        if (previewPanel == null) {
            return;
        }
        final Object viewerPanel = readFieldOrNull(previewPanel, PREVIEW_PANEL_OWNER_FIELD);
        final Object viewer =
                viewerPanel == null ? null : HostHandleBinder.tryInvokeZeroArg(viewerPanel, VIEWER_PANEL_MAIN_GETTER);
        if (viewer == null || !VIEWER_CLASS.equals(viewer.getClass().getName())) {
            return;
        }
        REGISTERED_VIEWERS.removeIf(entry -> entry.isCleared() || entry.viewer.get() == viewer);
        REGISTERED_VIEWERS.add(new RegisteredViewer(new WeakReference<>(previewPanel), new WeakReference<>(viewer)));
        attachPhysicsTableContextMenusAsync(viewer);
        notifyOpenWaiters();
    }

    private static void attachPhysicsTableContextMenusAsync(final Object viewer) {
        final Runnable attachAction = () -> attachPhysicsTableContextMenus(viewer);
        if (SwingUtilities.isEventDispatchThread()) {
            attachAction.run();
        } else {
            SwingUtilities.invokeLater(attachAction);
        }
    }

    static void attachPhysicsTableContextMenus(final Object viewer) {
        if (viewer == null) {
            return;
        }
        try {
            final Object panel = invoke(viewer, VIEWER_PANEL_GETTER);
            if (panel == null) {
                return;
            }
            final Object physicsPanel = invoke(panel, VIEWER_PANEL_PHYSICS_GETTER);
            if (physicsPanel == null) {
                return;
            }
            final Object outputPanel = readFieldOrNull(physicsPanel, VIEWER_PHYSICS_OUTPUT_PANEL_FIELD);
            final Object outputTable =
                    outputPanel == null ? null : readFieldOrNull(outputPanel, VIEWER_PHYSICS_TABLE_FIELD);
            if (outputTable instanceof javax.swing.JTable swingOutputTable) {
                PhysicsTableContextMenuHook.attach(
                        swingOutputTable,
                        ContextMenuRegistry.Location.PHYSICS_OUTPUT_TABLE,
                        NativePhysicsWindowController::safeSelectedGroupId);
            }
            final Object pendulumContainer = readFieldOrNull(physicsPanel, VIEWER_PHYSICS_PENDULUM_PANEL_FIELD);
            final Object pendulumTablePanel = pendulumContainer == null
                    ? null
                    : readFieldOrNull(pendulumContainer, VIEWER_PHYSICS_PENDULUM_TABLE_PANEL_FIELD);
            final Object pendulumTable =
                    pendulumTablePanel == null ? null : readFieldOrNull(pendulumTablePanel, VIEWER_PHYSICS_TABLE_FIELD);
            if (pendulumTable instanceof javax.swing.JTable swingPendulumTable) {
                PhysicsTableContextMenuHook.attach(
                        swingPendulumTable,
                        ContextMenuRegistry.Location.PHYSICS_PENDULUM_TABLE,
                        NativePhysicsWindowController::safeSelectedGroupId);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    DIAGNOSTIC_COMPONENT, ATTACH_CONTEXT_MENU_FAILED_MESSAGE, failure);
        }
    }

    private static String safeSelectedGroupId() {
        try {
            return selectedGroupId(NativePhysicsSimulatorBridge.hostContext());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return "";
        }
    }

    static void notifyOpenWaiters() {
        for (final Runnable waiter : OPEN_WAITERS) {
            try {
                waiter.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    static int openWaiterCountForTest() {
        return OPEN_WAITERS.size();
    }

    /** Reads the cursor-tracking parameter bindings stored on the active model. */
    static List<PhysicsSimulatorService.CursorTrackingBinding> cursorTrackingSettings() {
        return EditorHostThread.dispatch(OPERATION_CURSOR, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            final List<PhysicsSimulatorService.CursorTrackingBinding> bindings = new ArrayList<>();
            final Map<String, String> parameterIdsByGuid = parameterIdsByGuid(context);
            for (final Object setting : trackCursorSettings(context)) {
                final String guid = NativePhysicsSimulatorBridge.guidValue(invoke(setting, TRACK_CURSOR_GUID_GETTER));
                final String parameterId = parameterIdsByGuid.get(guid);
                if (parameterId == null) {
                    continue;
                }
                bindings.add(new PhysicsSimulatorService.CursorTrackingBinding(
                        parameterId,
                        axisOf(invoke(setting, TRACK_CURSOR_VALUE_GETTER)),
                        readFloat(invoke(setting, TRACK_CURSOR_WEIGHT_GETTER), 0.0F)));
            }
            return bindings;
        });
    }

    /** Replaces the cursor-tracking parameter bindings stored on the active model. */
    static List<PhysicsSimulatorService.CursorTrackingBinding> replaceCursorTrackingSettings(
            final List<PhysicsSimulatorService.CursorTrackingBinding> bindings) {
        Objects.requireNonNull(bindings, "bindings");
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        return EditorHostThread.dispatch(OPERATION_REPLACE_CURSOR, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            final Map<String, Object> guidsByParameterId = guidsByParameterId(context);
            final Object viewerSetting = invoke(context.source(), MODEL_VIEWER_SETTING_GETTER);
            final List<Object> settings = trackCursorSettings(context);
            final List<PhysicsSimulatorService.CursorTrackingBinding> existing = cursorTrackingSettings();
            final List<Object> nextEntries = new ArrayList<>(bindings.size());
            for (final PhysicsSimulatorService.CursorTrackingBinding binding : bindings) {
                final Object guid = guidsByParameterId.get(binding.parameterId());
                if (guid == null) {
                    throw new IllegalArgumentException(ERR_UNKNOWN_PARAMETER);
                }
                final Object setting = newInstance(
                        type(context.loader(), TRACK_CURSOR_CLASS),
                        new Class<?>[] {
                            type(context.loader(), NativePhysicsSimulatorBridge.PARAMETER_GUID_CLASS),
                            type(context.loader(), TRACK_CURSOR_TYPE_CLASS)
                        },
                        guid,
                        trackCursorType(context.loader(), binding.axis()));
                invoke(setting, TRACK_CURSOR_WEIGHT_SETTER, Float.valueOf(binding.weight()));
                nextEntries.add(setting);
            }
            if (sameCursorBindings(existing, bindings)) {
                return existing;
            }
            final List<Object> beforeEntries = new ArrayList<>(settings);
            final Object undoTarget = viewerSetting != null ? viewerSetting : context.source();
            final String subjectId = "physics:cursor-tracking";
            authoring
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(OP_REPLACE_CURSOR, LABEL_REPLACE_CURSOR)
                            .subject(subjectId)
                            .refusalLabel("PhysicsSimulator.replaceCursorTrackingSettings")
                            .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                    edit,
                                    transactionLabel,
                                    undoTarget,
                                    () -> invoke(context.source(), UPDATE_MODEL_INSTANCES)))
                            .mutate(() -> {
                                settings.clear();
                                settings.addAll(nextEntries);
                                invoke(context.source(), UPDATE_MODEL_INSTANCES);
                            })
                            .verifyApplied(() -> settings.size() == nextEntries.size())
                            .compensate(() -> {
                                settings.clear();
                                settings.addAll(beforeEntries);
                                invoke(context.source(), UPDATE_MODEL_INSTANCES);
                            })
                            .restored(() -> settings.size() == beforeEntries.size())
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoring.notifyCommitted(subjectId, LABEL_REPLACE_CURSOR))
                            .build());
            return cursorTrackingSettings();
        });
    }

    private static boolean sameCursorBindings(
            final List<PhysicsSimulatorService.CursorTrackingBinding> existing,
            final List<PhysicsSimulatorService.CursorTrackingBinding> requested) {
        if (existing.size() != requested.size()) {
            return false;
        }
        for (int i = 0; i < existing.size(); i++) {
            final PhysicsSimulatorService.CursorTrackingBinding left = existing.get(i);
            final PhysicsSimulatorService.CursorTrackingBinding right = requested.get(i);
            if (!Objects.equals(left.parameterId(), right.parameterId())
                    || left.axis() != right.axis()
                    || Math.abs(left.weight() - right.weight()) > CURSOR_WEIGHT_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    /** Resets every parameter of the active model to its authored default value. */
    static void resetParametersToDefault() {
        EditorHostThread.dispatch(OPERATION_RESET_PARAMETERS, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            if (context.parameterSet() == null) {
                return null;
            }
            for (final Object parameter : asList(invoke(context.parameterSet(), GET_PARAMETERS))) {
                if (parameter == null) {
                    continue;
                }
                final Object parameterSource = invoke(parameter, NativePhysicsSimulatorBridge.GET_SOURCE);
                invoke(
                        parameter,
                        VALUE_SETTER,
                        Float.valueOf(readFloat(invoke(parameterSource, DEFAULT_VALUE_GETTER), 0.0F)));
            }
            invoke(context.source(), UPDATE_MODEL_INSTANCES);
            repaintCanvas(context);
            return null;
        });
    }

    /** Refreshes the live Physics Settings panel if the simulator window is open. */
    static void refreshOpenPhysicsPanel() {
        refreshOpenPhysicsPanel(ViewerWindow::find, NativePhysicsWindowController::refreshPhysicsPanel);
    }

    static void refreshOpenPhysicsPanel(
            final Supplier<ViewerWindow> windowFinder, final java.util.function.Consumer<Object> panelRefresher) {
        Objects.requireNonNull(windowFinder, "windowFinder");
        Objects.requireNonNull(panelRefresher, "panelRefresher");
        final Runnable refreshAction = () -> {
            try {
                final ViewerWindow window = windowFinder.get();
                if (window == null || window.viewer() == null) {
                    return;
                }
                panelRefresher.accept(window.viewer());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        DIAGNOSTIC_COMPONENT, REFRESH_PANEL_FAILED_MESSAGE, failure);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            refreshAction.run();
        } else {
            SwingUtilities.invokeLater(refreshAction);
        }
    }

    private static void refreshPhysicsPanel(final Object viewer) {
        final Object panel = invoke(viewer, VIEWER_PANEL_GETTER);
        if (panel == null) {
            return;
        }
        final Object physicsPanel = invoke(panel, VIEWER_PANEL_PHYSICS_GETTER);
        if (physicsPanel == null) {
            return;
        }
        final Object groupRefresh = readFieldOrNull(physicsPanel, VIEWER_PHYSICS_GROUP_REFRESH_FIELD);
        if (groupRefresh != null) {
            invoke(groupRefresh, KOTLIN_FUNCTION_INVOKE, new Object[] {null});
        }
        invoke(physicsPanel, VIEWER_PHYSICS_REFRESH_TABLES_METHOD);
    }

    /** Pushes a reset calculation FPS value into an open simulator FPS combo. */
    static void refreshCalculationFps(final Integer fps) {
        final ViewerWindow window = ViewerWindow.find();
        if (window == null || fps == null) {
            return;
        }
        final Object combo = readFieldOrNull(window.viewer(), VIEWER_FPS_COMBO_FIELD);
        if (combo == null) {
            return;
        }
        final Object items = invoke(combo, FPS_COMBO_ITEMS);
        if (items instanceof List<?> values) {
            final int index = values.indexOf(fps);
            if (index >= 0) {
                invoke(combo, FPS_COMBO_SELECTED_INDEX, Integer.valueOf(index));
            }
        }
    }

    /** Mirrors an auto-update-max-output choice into any open output-settings dialog checkbox. */
    static void applyAutoUpdateMaxOutputCheckbox(final boolean selected) {
        final ViewerWindow window = ViewerWindow.find();
        if (window == null) {
            return;
        }
        final Object dialogs = invoke(window.viewer(), VIEWER_DIALOGS_GETTER);
        if (!(dialogs instanceof Map<?, ?> open)) {
            return;
        }
        for (final Object dialog : open.values()) {
            if (!isOutputSettingsDialog(dialog)) {
                continue;
            }
            final Object checkbox = invoke(dialog, OUTPUT_SETTINGS_CHECKBOX_GETTER);
            if (checkbox != null) {
                invoke(checkbox, CHECKBOX_SELECTED_SETTER, Boolean.valueOf(selected));
            }
        }
    }

    /** Reads the state of the live Physics Simulator window. */
    static PhysicsSimulatorService.SimulatorWindowState windowState() {
        return EditorHostThread.dispatch(OPERATION_WINDOW_STATE, () -> snapshot(ViewerWindow.find()));
    }

    /** Requests the Physics Simulator window and waits briefly off-EDT for it to show. */
    static PhysicsSimulatorService.SimulatorWindowState openWindow() {
        return openWindow(
                NativePhysicsWindowController::openOnEdt,
                ViewerWindow::find,
                NativePhysicsWindowController::snapshot,
                OPEN_WAIT_TIMEOUT_MILLIS);
    }

    static PhysicsSimulatorService.SimulatorWindowState openWindow(
            final Supplier<PhysicsSimulatorService.SimulatorWindowState> triggerOnEdt,
            final Supplier<ViewerWindow> windowFinder,
            final Function<ViewerWindow, PhysicsSimulatorService.SimulatorWindowState> snapshotter,
            final long timeoutMillis) {
        if (SwingUtilities.isEventDispatchThread()) {
            return triggerOnEdt.get();
        }
        final CompletableFuture<ViewerWindow> opened = new CompletableFuture<>();
        final Runnable checkOpened = () -> {
            if (opened.isDone()) {
                return;
            }
            final ViewerWindow found = windowFinder.get();
            if (found != null) {
                opened.complete(found);
            }
        };
        final AWTEventListener awtListener = event -> {
            if (isWindowShownEvent(event)) {
                checkOpened.run();
            }
        };
        final Toolkit toolkit = Toolkit.getDefaultToolkit();
        OPEN_WAITERS.add(checkOpened);
        toolkit.addAWTEventListener(awtListener, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.HIERARCHY_EVENT_MASK);
        try {
            final PhysicsSimulatorService.SimulatorWindowState immediate =
                    EditorHostThread.dispatch(OPERATION_OPEN_WINDOW, triggerOnEdt);
            if (immediate.open()) {
                return immediate;
            }
            try {
                final ViewerWindow found = opened.get(timeoutMillis, TimeUnit.MILLISECONDS);
                return EditorHostThread.dispatch(OPERATION_WINDOW_STATE, () -> snapshotter.apply(found));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return immediate;
            } catch (TimeoutException | ExecutionException finishedWithoutWindow) {
                return EditorHostThread.dispatch(OPERATION_WINDOW_STATE, () -> snapshotter.apply(windowFinder.get()));
            }
        } finally {
            OPEN_WAITERS.remove(checkOpened);
            toolkit.removeAWTEventListener(awtListener);
            opened.cancel(false);
        }
    }

    private static boolean isWindowShownEvent(final AWTEvent event) {
        if (event instanceof WindowEvent windowEvent) {
            return windowEvent.getID() == WindowEvent.WINDOW_OPENED;
        }
        if (event instanceof HierarchyEvent hierarchyEvent) {
            return hierarchyEvent.getID() == HierarchyEvent.HIERARCHY_CHANGED
                    && (hierarchyEvent.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0;
        }
        return false;
    }

    private static PhysicsSimulatorService.SimulatorWindowState openOnEdt() {
        final ViewerWindow existing = ViewerWindow.find();
        if (existing != null) {
            existing.focus();
            return snapshot(existing);
        }
        final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
        final String cubismVersion = NativePhysicsSimulatorBridge.cubismVersion();
        final String controllerClassName = resolveVersionedHostSymbol(cubismVersion, APP_CONTROLLER_CLASS_SYMBOL);
        final String singletonFieldName =
                resolveVersionedHostSymbol(cubismVersion, APP_CONTROLLER_SINGLETON_FIELD_SYMBOL);
        if (controllerClassName == null || singletonFieldName == null) {
            throw new UnsupportedOperationException(
                    "Physics Simulator window controller symbol is unavailable for host version");
        }
        final Class<?> controllerClass = type(context.loader(), controllerClassName);
        final Object controller = NativePhysicsSimulatorBridge.getStaticField(controllerClass, singletonFieldName);
        final Object app = context.app();
        SwingUtilities.invokeLater(() -> invoke(controller, OPEN_SIMULATOR, app));
        return snapshot(ViewerWindow.find());
    }

    /** Closes the Physics Simulator window when it is open. */
    static boolean closeWindow() {
        final ViewerWindow window = ViewerWindow.find();
        if (window == null) {
            return false;
        }
        return EditorHostThread.dispatch(OPERATION_CLOSE_WINDOW, () -> {
            window.close();
            return Boolean.TRUE;
        });
    }

    /** Applies menu, preview, playback, and editing controls to the live simulator window. */
    static PhysicsSimulatorService.SimulatorWindowState configureWindow(
            final PhysicsSimulatorService.WindowControlRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(OPERATION_CONFIGURE_WINDOW, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            applyModelScopedControls(context, request);
            final ViewerWindow window = ViewerWindow.find();
            if (!requiresWindow(request)) {
                return snapshot(window);
            }
            if (window == null) {
                throw new IllegalStateException(ERR_WINDOW_CLOSED);
            }
            applyWindowFlags(window, request);
            applyTabSelection(window, request);
            applyGroupSelection(context, request.selectedGroupId());
            applyPreviewMode(window, request.previewMode());
            applyPlayback(window, request);
            applyFadeAndPlaylistSelection(window, request);
            applyEditingActions(context, window, request);
            invoke(context.source(), UPDATE_MODEL_INSTANCES);
            return snapshot(window);
        });
    }

    /** Reads playlists and scene groups of the linked animation document. */
    static PhysicsSimulatorService.PlaylistCatalog playlists() {
        return NativeSceneBlendingBridge.playlists();
    }

    /** Mutates playlists or scene groups of the linked animation document. */
    static PhysicsSimulatorService.PlaylistCatalog managePlaylists(
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        return NativeSceneBlendingBridge.managePlaylists(request);
    }

    private static void applyModelScopedControls(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.WindowControlRequest request) {
        if (request.calculationFps() != null) {
            invoke(context.settingsSet(), NativePhysicsSimulatorBridge.SET_SETTING_FPS, request.calculationFps());
            invoke(context.settingsSet(), NativePhysicsSimulatorBridge.SETUP, context.source());
            refreshCalculationFps(request.calculationFps());
        }
        if (request.autoUpdateMaxOutput() != null) {
            NativePhysicsSimulationEngine.applyAutoUpdateMaxOutput(
                    context, request.autoUpdateMaxOutput().booleanValue());
        }
        if (request.angleInterpolationEnabled() != null) {
            writeAngleInterpolation(context, request.angleInterpolationEnabled().booleanValue());
        }
        if (request.resetParametersToDefault()) {
            resetParametersToDefault();
        }
    }

    private static boolean requiresWindow(final PhysicsSimulatorService.WindowControlRequest request) {
        return request.activeTab() != null
                || request.selectedGroupId() != null
                || request.previewMode() != null
                || (request.selectedPlaylistId() != null
                        && !request.selectedPlaylistId().isBlank())
                || (request.selectedSceneItem() != null
                        && !request.selectedSceneItem().isBlank())
                || request.physicsEnabled() != null
                || request.cursorTrackingEnabled() != null
                || request.autoBlinkEnabled() != null
                || request.breathEnabled() != null
                || request.hitAreaVisible() != null
                || request.physicsLogEnabled() != null
                || request.loopEnabled() != null
                || request.shuffleEnabled() != null
                || request.fadeType() != null
                || request.fadeDurationMs() != null
                || request.intervalMs() != null
                || request.playbackAction() != PhysicsSimulatorService.PlaybackAction.NONE
                || request.triggerRandomPose()
                || request.undo()
                || request.redo()
                || request.copyOutputRows()
                || request.pasteOutputRows();
    }

    private static void applyWindowFlags(
            final ViewerWindow window, final PhysicsSimulatorService.WindowControlRequest request) {
        final Object viewerState = invoke(window.viewer(), VIEWER_STATE_GETTER);
        setFlag(viewerState, request.physicsEnabled(), FLAG_PHYSICS_SETTER);
        setFlag(viewerState, request.cursorTrackingEnabled(), FLAG_CURSOR_SETTER);
        setFlag(viewerState, request.autoBlinkEnabled(), FLAG_AUTO_BLINK_SETTER);
        setFlag(viewerState, request.breathEnabled(), FLAG_BREATH_SETTER);
        setFlag(viewerState, request.physicsLogEnabled(), FLAG_PHYSICS_LOG_SETTER);
        setFlag(viewerState, request.loopEnabled(), FLAG_LOOP_SETTER);
        if (request.hitAreaVisible() != null) {
            final Object panel = invoke(window.viewer(), VIEWER_PANEL_GETTER);
            final Object drawPanel = invoke(panel, VIEWER_PANEL_MODEL_DRAW_GETTER);
            invoke(drawPanel, HIT_AREA_WRITE, request.hitAreaVisible());
        }
        if (request.shuffleEnabled() != null) {
            final Object motionManager = invoke(window.viewer(), VIEWER_MOTION_MANAGER_GETTER);
            final Object shuffle = invoke(motionManager, MOTION_MANAGER_SHUFFLE_GETTER);
            invoke(shuffle, SHUFFLE_STATE_WRITE, request.shuffleEnabled());
        }
    }

    private static void setFlag(final Object viewerState, final Boolean value, final String setter) {
        if (value == null || viewerState == null) {
            return;
        }
        invoke(viewerState, setter, value);
    }

    private static void applyTabSelection(
            final ViewerWindow window, final PhysicsSimulatorService.WindowControlRequest request) {
        if (request.activeTab() == null) {
            return;
        }
        final Object panel = invoke(window.viewer(), VIEWER_PANEL_GETTER);
        final Object tabs = invoke(panel, VIEWER_PANEL_TABS_GETTER);
        final Object swingTabs = invoke(tabs, TABS_SWING_GETTER);
        invoke(
                swingTabs,
                TAB_SELECTED_INDEX_WRITE,
                Integer.valueOf(
                        request.activeTab() == PhysicsSimulatorService.SimulatorTab.PHYSICS
                                ? TAB_INDEX_PHYSICS
                                : TAB_INDEX_PLAYLIST));
    }

    private static void applyGroupSelection(
            final NativePhysicsSimulatorBridge.HostContext context, final String selectedGroupId) {
        if (selectedGroupId == null || selectedGroupId.isBlank()) {
            return;
        }
        for (final Object nativeGroup : asList(invoke(context.settingsSet(), GET_SOURCES))) {
            if (nativeGroup != null && selectedGroupId.equals(groupIdOf(nativeGroup))) {
                invoke(context.settingsSet(), SELECTED_PHYSICS_SETTING_SETTER, invoke(nativeGroup, GROUP_GUID_GETTER));
                return;
            }
        }
        throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
    }

    private static void applyPreviewMode(
            final ViewerWindow window, final PhysicsSimulatorService.PreviewMode previewMode) {
        if (previewMode == null) {
            return;
        }
        final int index =
                switch (previewMode) {
                    case MODE_B -> PREVIEW_MODE_B_INDEX;
                    case POSE_ADJUST -> PREVIEW_MODE_POSE_ADJUST_INDEX;
                    default -> PREVIEW_MODE_A_INDEX;
                };
        NativePhysicsSimulatorBridge.setField(window.viewer(), VIEWER_PREVIEW_MODE_FIELD, Integer.valueOf(index));
    }

    private static void applyPlayback(
            final ViewerWindow window, final PhysicsSimulatorService.WindowControlRequest request) {
        if (request.playbackAction() == PhysicsSimulatorService.PlaybackAction.NONE) {
            return;
        }
        final Object motionManager = invoke(window.viewer(), VIEWER_MOTION_MANAGER_GETTER);
        final Object shuffle = invoke(motionManager, MOTION_MANAGER_SHUFFLE_GETTER);
        switch (request.playbackAction()) {
            case PLAY, NEXT -> invoke(shuffle, SHUFFLE_STATE_WRITE, Boolean.TRUE);
            case STOP -> invoke(shuffle, SHUFFLE_STATE_WRITE, Boolean.FALSE);
            case TOGGLE_PLAY ->
                invoke(
                        shuffle,
                        SHUFFLE_STATE_WRITE,
                        Boolean.valueOf(!readBoolean(invoke(shuffle, SHUFFLE_STATE_READ), false)));
            default -> {}
        }
    }

    private static void applyFadeAndPlaylistSelection(
            final ViewerWindow window, final PhysicsSimulatorService.WindowControlRequest request) {
        if (request.fadeType() != null) {
            invoke(
                    invoke(window.viewer(), VIEWER_FADE_TYPE_GETTER),
                    FPS_COMBO_SELECTED_INDEX,
                    Integer.valueOf(fadeIndexOf(request.fadeType())));
        }
        if (request.fadeDurationMs() != null) {
            setSlidableValue(
                    invoke(window.viewer(), VIEWER_FADE_DURATION_GETTER),
                    request.fadeDurationMs().intValue());
        }
        if (request.intervalMs() != null) {
            setSlidableValue(
                    invoke(window.viewer(), VIEWER_INTERVAL_GETTER),
                    request.intervalMs().intValue());
        }
        if (request.selectedPlaylistId() != null
                && !request.selectedPlaylistId().isBlank()) {
            NativeSceneBlendingBridge.selectPlaylist(window, request.selectedPlaylistId());
        }
        if (request.selectedSceneItem() != null && !request.selectedSceneItem().isBlank()) {
            NativeSceneBlendingBridge.selectSceneGroup(window, request.selectedSceneItem());
        }
    }

    private static int fadeIndexOf(final PhysicsSimulatorService.FadeType fadeType) {
        return switch (fadeType) {
            case LINEAR -> FADE_INDEX_LINEAR;
            case EASE -> FADE_INDEX_EASE;
            default -> FADE_INDEX_NONE;
        };
    }

    private static void setSlidableValue(final Object slidable, final int value) {
        if (slidable == null) {
            throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
        }
        invoke(slidable, SLIDABLE_VALUE_WRITE, Integer.valueOf(value));
    }

    private static void applyEditingActions(
            final NativePhysicsSimulatorBridge.HostContext context,
            final ViewerWindow window,
            final PhysicsSimulatorService.WindowControlRequest request) {
        final Object panel = invoke(window.viewer(), VIEWER_PANEL_GETTER);
        final Object physicsPanel = invoke(panel, VIEWER_PANEL_PHYSICS_GETTER);
        if (request.copyOutputRows()) {
            invoke(physicsPanel, OUTPUT_ROWS_COPY);
        }
        if (request.pasteOutputRows()) {
            invoke(physicsPanel, OUTPUT_ROWS_PASTE);
        }
        if (request.undo()) {
            applyEditHistory(context, UNDO_ACTION);
        }
        if (request.redo()) {
            applyEditHistory(context, REDO_ACTION);
        }
        if (request.triggerRandomPose()) {
            triggerRandomPose(window);
        }
    }

    /** Moves the modeling document Undo position through Cubism's own Undo manager. */
    private static void applyEditHistory(final NativePhysicsSimulatorBridge.HostContext context, final String action) {
        final Object editMode = invoke(context.document(), EDIT_MODE_MODELING_GETTER);
        final Object undoManager = invoke(editMode, UNDO_MANAGER_GETTER);
        invoke(undoManager, action);
    }

    /**
     * Triggers the simulator random-pose menu item via {@link NativeRandomPoseBridge}.
     */
    static void triggerRandomPose(final ViewerWindow window) {
        NativeRandomPoseBridge.triggerRandomPose(window);
    }

    private static List<Object> mutableList(final Object value) {
        if (!(value instanceof List<?> list)) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        // Verified host list is narrowed to mutable List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> mutable = (List<Object>) list;
        return mutable;
    }

    private static Object readFieldOrNull(final Object target, final String name) {
        try {
            return getField(target, name);
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static PhysicsSimulatorService.SimulatorWindowState snapshot(final ViewerWindow window) {
        return snapshot(NativePhysicsSimulatorBridge.hostContext(), window);
    }

    static PhysicsSimulatorService.SimulatorWindowState snapshot(
            final NativePhysicsSimulatorBridge.HostContext context, final ViewerWindow window) {
        if (window == null) {
            final PhysicsSimulatorService.SimulatorWindowState closed =
                    PhysicsSimulatorService.SimulatorWindowState.closed(true);
            return new PhysicsSimulatorService.SimulatorWindowState(
                    true,
                    false,
                    closed.activeTab(),
                    selectedGroupId(context),
                    closed.physicsEnabled(),
                    closed.cursorTrackingEnabled(),
                    closed.autoBlinkEnabled(),
                    closed.breathEnabled(),
                    closed.hitAreaVisible(),
                    closed.physicsLogEnabled(),
                    angleInterpolation(context),
                    autoUpdateMaxOutput(context),
                    settingFps(context),
                    closed.previewZoom(),
                    closed.previewMode(),
                    closed.playing(),
                    closed.loopEnabled(),
                    closed.shuffleEnabled(),
                    closed.fadeType(),
                    closed.fadeDurationMs(),
                    closed.intervalMs(),
                    closed.selectedPlaylistId(),
                    closed.selectedSceneItem());
        }
        final Object viewer = window.viewer();
        final Object viewerState = invoke(viewer, VIEWER_STATE_GETTER);
        final Object panel = invoke(viewer, VIEWER_PANEL_GETTER);
        final Object drawPanel = invoke(panel, VIEWER_PANEL_MODEL_DRAW_GETTER);
        final Object tabs = invoke(invoke(panel, VIEWER_PANEL_TABS_GETTER), TABS_SWING_GETTER);
        final Object motionManager = invoke(viewer, VIEWER_MOTION_MANAGER_GETTER);
        final Object shuffle = invoke(motionManager, MOTION_MANAGER_SHUFFLE_GETTER);
        return new PhysicsSimulatorService.SimulatorWindowState(
                true,
                true,
                readInt(invoke(tabs, TAB_SELECTED_INDEX_READ), TAB_INDEX_PHYSICS) == TAB_INDEX_PLAYLIST
                        ? PhysicsSimulatorService.SimulatorTab.PLAYLIST
                        : PhysicsSimulatorService.SimulatorTab.PHYSICS,
                selectedGroupId(context),
                readBoolean(invoke(viewerState, FLAG_PHYSICS_GETTER), false),
                readBoolean(invoke(viewerState, FLAG_CURSOR_GETTER), false),
                readBoolean(invoke(viewerState, FLAG_AUTO_BLINK_GETTER), false),
                readBoolean(invoke(viewerState, FLAG_BREATH_GETTER), false),
                readBoolean(invoke(drawPanel, HIT_AREA_READ), false),
                readBoolean(invoke(viewerState, FLAG_PHYSICS_LOG_GETTER), false),
                angleInterpolation(context),
                autoUpdateMaxOutput(context),
                settingFps(context),
                readFloat(readFieldOrNull(viewer, VIEWER_PREVIEW_ZOOM_FIELD), NEUTRAL_ZOOM),
                previewModeOf(readInt(readFieldOrNull(viewer, VIEWER_PREVIEW_MODE_FIELD), PREVIEW_MODE_A_INDEX)),
                readPlayingState(viewerState),
                readBoolean(invoke(viewerState, FLAG_LOOP_GETTER), false),
                readBoolean(invoke(shuffle, SHUFFLE_STATE_READ), false),
                readFadeType(viewer),
                readSlidableInt(viewer, VIEWER_FADE_DURATION_GETTER, DEFAULT_FADE_DURATION_MILLIS),
                readSlidableInt(viewer, VIEWER_INTERVAL_GETTER, DEFAULT_INTERVAL_MILLIS),
                NativeSceneBlendingBridge.selectedPlaylistId(window),
                NativeSceneBlendingBridge.selectedSceneGroupId(window));
    }

    private static boolean readPlayingState(final Object viewerState) {
        if (viewerState == null) {
            return false;
        }
        return readBoolean(HostHandleBinder.tryInvokeZeroArg(viewerState, FLAG_PLAYING_GETTER), false);
    }

    private static PhysicsSimulatorService.FadeType readFadeType(final Object viewer) {
        final Object combo = HostHandleBinder.tryInvokeZeroArg(viewer, VIEWER_FADE_TYPE_GETTER);
        if (combo == null) {
            return PhysicsSimulatorService.FadeType.NONE;
        }
        return fadeTypeOf(
                readInt(HostHandleBinder.tryInvokeZeroArg(combo, COMBO_SELECTED_INDEX_READ), FADE_INDEX_NONE));
    }

    private static PhysicsSimulatorService.FadeType fadeTypeOf(final int index) {
        return switch (index) {
            case FADE_INDEX_LINEAR -> PhysicsSimulatorService.FadeType.LINEAR;
            case FADE_INDEX_EASE -> PhysicsSimulatorService.FadeType.EASE;
            default -> PhysicsSimulatorService.FadeType.NONE;
        };
    }

    private static int readSlidableInt(final Object viewer, final String getter, final int fallback) {
        final Object slidable = HostHandleBinder.tryInvokeZeroArg(viewer, getter);
        if (slidable == null) {
            return fallback;
        }
        return readInt(HostHandleBinder.tryInvokeZeroArg(slidable, SLIDABLE_VALUE_READ), fallback);
    }

    private static PhysicsSimulatorService.PreviewMode previewModeOf(final int index) {
        return switch (index) {
            case PREVIEW_MODE_B_INDEX -> PhysicsSimulatorService.PreviewMode.MODE_B;
            case PREVIEW_MODE_POSE_ADJUST_INDEX -> PhysicsSimulatorService.PreviewMode.POSE_ADJUST;
            default -> PhysicsSimulatorService.PreviewMode.MODE_A;
        };
    }

    private static String selectedGroupId(final NativePhysicsSimulatorBridge.HostContext context) {
        final Object selected = invoke(context.settingsSet(), SELECTED_PHYSICS_SETTING_GETTER);
        final String guid = guidText(selected);
        if (guid.isEmpty()) {
            return "";
        }
        for (final Object nativeGroup : asList(invoke(context.settingsSet(), GET_SOURCES))) {
            if (nativeGroup != null && guid.equals(guidText(invoke(nativeGroup, GROUP_GUID_GETTER)))) {
                return groupIdOf(nativeGroup);
            }
        }
        return "";
    }

    private static Integer settingFps(final NativePhysicsSimulatorBridge.HostContext context) {
        final Object raw = invoke(context.settingsSet(), GET_SETTING_FPS);
        return raw instanceof Integer fps ? fps : null;
    }

    private static boolean angleInterpolation(final NativePhysicsSimulatorBridge.HostContext context) {
        try {
            final Object companion = NativePhysicsSimulatorBridge.getStaticField(
                    type(context.loader(), ANGLE_INTERPOLATION_CLASS), ANGLE_INTERPOLATION_COMPANION_FIELD);
            return readBoolean(invoke(companion, ANGLE_INTERPOLATION_READ), true);
        } catch (RuntimeException | LinkageError failure) {
            return true;
        }
    }

    private static void writeAngleInterpolation(
            final NativePhysicsSimulatorBridge.HostContext context, final boolean enabled) {
        final Object companion = NativePhysicsSimulatorBridge.getStaticField(
                type(context.loader(), ANGLE_INTERPOLATION_CLASS), ANGLE_INTERPOLATION_COMPANION_FIELD);
        invoke(companion, ANGLE_INTERPOLATION_WRITE, Boolean.valueOf(enabled));
    }

    private static boolean autoUpdateMaxOutput(final NativePhysicsSimulatorBridge.HostContext context) {
        try {
            final Object config = NativePhysicsSimulatorBridge.getStaticField(
                    type(context.loader(), CONFIG_CLASS), CONFIG_SINGLETON_FIELD);
            return readBoolean(invoke(config, CONFIG_READ, AUTO_UPDATE_MAX_OUTPUT_CONFIG_KEY, Boolean.TRUE), true);
        } catch (RuntimeException | LinkageError failure) {
            return true;
        }
    }

    private static boolean isOutputSettingsDialog(final Object dialog) {
        if (dialog == null) {
            return false;
        }
        final String expectedClass = resolveVersionedHostSymbol(
                NativePhysicsSimulatorBridge.cubismVersion(), OUTPUT_SETTINGS_DIALOG_CLASS_SYMBOL);
        return expectedClass != null && expectedClass.equals(dialog.getClass().getName());
    }

    static String resolveVersionedHostSymbol(final String cubismVersion, final String id) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return null;
        }
        return ReviewedResourceTable.optionalHostSymbol(cubismVersion, id).orElse(null);
    }

    private static List<Object> trackCursorSettings(final NativePhysicsSimulatorBridge.HostContext context) {
        final Object viewerSetting = invoke(context.source(), MODEL_VIEWER_SETTING_GETTER);
        if (viewerSetting == null) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        return mutableList(invoke(viewerSetting, TRACK_CURSOR_LIST_GETTER));
    }

    private static Map<String, String> parameterIdsByGuid(final NativePhysicsSimulatorBridge.HostContext context) {
        final Map<String, String> byGuid = new LinkedHashMap<>();
        if (context.parameterSet() == null) {
            return byGuid;
        }
        for (final Object parameter : asList(invoke(context.parameterSet(), GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final String guid = NativePhysicsSimulatorBridge.guidValue(invoke(parameter, GET_GUID));
            final Object rawId = invoke(parameter, NativePhysicsSimulatorBridge.GET_ID);
            final Object idValue = rawId == null ? null : invoke(rawId, NativePhysicsSimulatorBridge.ID_STRING);
            if (!guid.isEmpty() && idValue instanceof String id) {
                byGuid.putIfAbsent(guid, id);
            }
        }
        return byGuid;
    }

    private static Map<String, Object> guidsByParameterId(final NativePhysicsSimulatorBridge.HostContext context) {
        final Map<String, Object> byId = new LinkedHashMap<>();
        if (context.parameterSet() == null) {
            return byId;
        }
        for (final Object parameter : asList(invoke(context.parameterSet(), GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final Object rawId = invoke(parameter, NativePhysicsSimulatorBridge.GET_ID);
            final Object idValue = rawId == null ? null : invoke(rawId, NativePhysicsSimulatorBridge.ID_STRING);
            if (idValue instanceof String id) {
                byId.putIfAbsent(id, invoke(parameter, GET_GUID));
            }
        }
        return byId;
    }

    private static PhysicsSimulatorService.CursorAxis axisOf(final Object rawType) {
        if (!(rawType instanceof Enum<?> value)) {
            return PhysicsSimulatorService.CursorAxis.NONE;
        }
        return switch (value.name()) {
            case AXIS_X -> PhysicsSimulatorService.CursorAxis.X;
            case AXIS_Y -> PhysicsSimulatorService.CursorAxis.Y;
            case AXIS_X_REVERSED -> PhysicsSimulatorService.CursorAxis.X_REVERSED;
            case AXIS_Y_REVERSED -> PhysicsSimulatorService.CursorAxis.Y_REVERSED;
            default -> PhysicsSimulatorService.CursorAxis.NONE;
        };
    }

    private static Object trackCursorType(final ClassLoader loader, final PhysicsSimulatorService.CursorAxis axis) {
        final String constant =
                switch (axis) {
                    case X -> AXIS_X;
                    case Y -> AXIS_Y;
                    case X_REVERSED -> AXIS_X_REVERSED;
                    case Y_REVERSED -> AXIS_Y_REVERSED;
                    default -> AXIS_NONE;
                };
        // Host TrackCursorType enum is resolved reflectively for Enum.valueOf lookup.
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Object resolved = Enum.valueOf(
                (Class<? extends Enum>) type(loader, TRACK_CURSOR_TYPE_CLASS), constant.toUpperCase(Locale.ROOT));
        return resolved;
    }

    private static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = HostHandleBinder.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        if (value instanceof String text) {
            return text;
        }
        return rawGuid.toString();
    }

    static void repaintCanvas(final NativePhysicsSimulatorBridge.HostContext context) {
        final Object pack = invoke(context.app(), COMPLETE_PACK_GETTER);
        if (pack == null) {
            return;
        }
        final Method repaint = HostHandleBinder.findMethod(pack.getClass(), REPAINT_CANVAS, boolean.class);
        if (repaint == null) {
            return;
        }
        try {
            HostHandleBinder.invokeMethod(repaint, pack, Boolean.FALSE);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A missing repaint hook must not fail a parameter reset.
        }
    }

    /** Weakly tracked preview panel and owning {@code ViewerUI_Main} controller. */
    private record RegisteredViewer(WeakReference<Object> previewPanel, WeakReference<Object> viewer) {

        boolean isCleared() {
            return previewPanel.get() == null || viewer.get() == null;
        }

        Window resolveWindow() {
            final Object panel = previewPanel.get();
            if (panel != null) {
                final Object component = HostHandleBinder.tryInvokeZeroArg(panel, COMPONENT_SWING_GETTER);
                if (component instanceof Component swingComponent && swingComponent.isShowing()) {
                    final Window ancestor = SwingUtilities.getWindowAncestor(swingComponent);
                    if (ancestor != null && ancestor.isShowing()) {
                        return ancestor;
                    }
                }
            }
            final Object owner = viewer.get();
            if (owner == null) {
                return null;
            }
            final Object dialogWrapper = HostHandleBinder.tryInvokeZeroArg(owner, VIEWER_DIALOG_WRAPPER_GETTER);
            final Object cWindow = dialogWrapper == null
                    ? null
                    : HostHandleBinder.tryInvokeZeroArg(dialogWrapper, DIALOG_WINDOW_WRAPPER_GETTER);
            final Object swingWindow =
                    cWindow == null ? null : HostHandleBinder.tryInvokeZeroArg(cWindow, WINDOW_SWING_GETTER);
            return swingWindow instanceof Window window && window.isShowing() ? window : null;
        }
    }

    /** Open Physics Simulator window discovered from the preview registry or Editor window list. */
    record ViewerWindow(Window window, Object viewer) {

        static ViewerWindow find() {
            for (final RegisteredViewer entry : REGISTERED_VIEWERS) {
                if (entry.isCleared()) {
                    REGISTERED_VIEWERS.remove(entry);
                    continue;
                }
                final Object viewer = entry.viewer().get();
                final Window window = entry.resolveWindow();
                if (viewer != null && window != null) {
                    return new ViewerWindow(window, viewer);
                }
            }
            for (final Window candidate : Window.getWindows()) {
                if (!candidate.isShowing()) {
                    continue;
                }
                final Object viewer = findViewer(candidate);
                if (viewer != null) {
                    return new ViewerWindow(candidate, viewer);
                }
            }
            return null;
        }

        void focus() {
            window.toFront();
        }

        void close() {
            window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
            if (window.isShowing()) {
                window.setVisible(false);
                window.dispose();
                if (window instanceof JDialog dialog) {
                    dialog.dispose();
                }
            }
        }

        private static Object findViewer(final Component component) {
            if (component == null) {
                return null;
            }
            if (VIEWER_MAIN_PANEL_CLASS.equals(component.getClass().getName())) {
                final Object owner = getField(component, VIEWER_MAIN_PANEL_OWNER_FIELD);
                if (owner != null && VIEWER_CLASS.equals(owner.getClass().getName())) {
                    return owner;
                }
            }
            if (component instanceof Container container) {
                for (final Component child : container.getComponents()) {
                    final Object viewer = findViewer(child);
                    if (viewer != null) {
                        return viewer;
                    }
                }
            }
            return null;
        }
    }
}
