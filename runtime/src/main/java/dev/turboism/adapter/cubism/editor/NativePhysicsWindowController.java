package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.getField;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.readBoolean;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.type;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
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
import javax.swing.JMenuItem;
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
    private static final String WINDOW_SWING_GETTER = "getJWindow";
    private static final String COMPONENT_SWING_GETTER = "getJComponent";
    private static final String VIEWER_PANEL_GETTER = hostSymbol("viewerPanelGetter");
    private static final String VIEWER_PANEL_MODEL_DRAW_GETTER = hostSymbol("viewerPanelModelDrawGetter");
    private static final String VIEWER_PANEL_TABS_GETTER = hostSymbol("viewerPanelTabsGetter");
    private static final String VIEWER_PANEL_PHYSICS_GETTER = hostSymbol("viewerPanelPhysicsGetter");
    private static final String VIEWER_STATE_GETTER = hostSymbol("viewerStateGetter");
    private static final String VIEWER_MENU_BAR_GETTER = hostSymbol("viewerMenuBarGetter");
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
    private static final String REPAINT_CANVAS = "repaintCanvas";
    private static final String COMPLETE_PACK_GETTER = "getCompletePack";

    private static final String SELECTED_PHYSICS_SETTING_GETTER = "getSelectedPhysicsSetting";
    private static final String SELECTED_PHYSICS_SETTING_SETTER = "setSelectedPhysicsSetting";
    private static final String GROUP_GUID_GETTER = "getGuid";
    private static final String GUID_UUID_GETTER = "getUuidString";

    private static final String SCENE_BLENDING_GETTER = "getSceneBlendingSettings";
    private static final String ANIMATION_GETTER = "getAnimation";
    private static final String ANIMATION_FILE_GETTER = hostSymbol("animationFileGetter");
    private static final String PLAYLISTS_GETTER = "getPlaylists";
    private static final String SCENE_GROUPS_GETTER = "getSceneGroups";
    private static final String SELECTED_PLAYLIST_GETTER = "getSelectedPlaylistGuid";
    private static final String SELECTED_PLAYLIST_SETTER = "setSelectedPlaylistGuid";
    private static final String SELECTED_SCENE_GROUP_GETTER = "getSelectedSceneGroupGuid";
    private static final String SELECTED_SCENE_GROUP_SETTER = "setSelectedSceneGroupGuid";
    private static final String PLAYLIST_ITEMS_GETTER = "getList";
    private static final String PLAYLIST_GUID_GETTER = "getGuid";
    private static final String PLAYLIST_NAME_GETTER = "getName";
    private static final String PLAYLIST_NAME_SETTER = "setName";
    private static final String PLAYLIST_CLASS =
            "com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending.PlaylistData";
    private static final String PLAYLIST_ITEM_CLASS =
            "com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending.PlaylistItemData";
    private static final String SCENE_GROUP_CLASS =
            "com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending.SceneGroupData";
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String ARRAY_LIST_CLASS = "com.live2d.type.CArrayList";
    private static final String EDIT_MODE_MODELING_GETTER = "getEditMode_modeling";
    private static final String UNDO_MANAGER_GETTER = "getUndoManager";
    private static final String UNDO_ACTION = "undo";
    private static final String REDO_ACTION = "redo";
    private static final String OUTPUT_ROWS_COPY = hostSymbol("outputRowsCopy");
    private static final String OUTPUT_ROWS_PASTE = hostSymbol("outputRowsPaste");
    private static final String RANDOM_POSE_LABEL_KEY = "CUB3-3266";

    private static final String MESSAGE_BUNDLE_CLASS = hostSymbol("nativePhysicsWindowController.messageBundleClass");
    private static final String MESSAGE_BUNDLE_INSTANCE_FIELD =
            hostSymbol("nativePhysicsWindowController.messageBundleInstanceField");
    private static final String MESSAGE_BUNDLE_LOOKUP = hostSymbol("nativePhysicsWindowController.messageBundleLookup");

    private static final String CONFIG_CLASS = "com.live2d.util.UUConfig";
    private static final String CONFIG_SINGLETON_FIELD =
            hostSymbol("nativePhysicsWindowController.configSingletonField");
    private static final String CONFIG_READ = hostSymbol("nativePhysicsWindowController.configRead");
    private static final String AUTO_UPDATE_MAX_OUTPUT_CONFIG_KEY =
            "ViewerPhysicsUI.checkBtnAutoUpdateOutput.isSelected";
    private static final String OUTPUT_SETTINGS_DIALOG_CLASS_SUFFIX = hostSymbol("outputSettingsDialogClassSuffix");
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
    private static final String PLAYLIST_ITEMS_SETTER = "setList";
    private static final String APP_CONTROLLER_CLASS = hostSymbol("nativePhysicsWindowController.appControllerClass");
    private static final String APP_CONTROLLER_SINGLETON_FIELD =
            hostSymbol("nativePhysicsWindowController.appControllerSingletonField");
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
    private static final String OPERATION_PLAYLISTS = "Read physics playlists";
    private static final String OPERATION_MANAGE_PLAYLISTS = "Manage physics playlists";
    private static final String ERR_WINDOW_CLOSED = "The Physics Simulator window is not open.";
    private static final String ERR_UNKNOWN_PARAMETER = "The requested parameter does not exist.";
    private static final String ERR_NO_ANIMATION = "The Physics Simulator has no linked animation document.";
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
                viewerPanel == null ? null : ReflectAccess.tryInvokeZeroArg(viewerPanel, VIEWER_PANEL_MAIN_GETTER);
        if (viewer == null || !VIEWER_CLASS.equals(viewer.getClass().getName())) {
            return;
        }
        REGISTERED_VIEWERS.removeIf(entry -> entry.isCleared() || entry.viewer.get() == viewer);
        REGISTERED_VIEWERS.add(new RegisteredViewer(new WeakReference<>(previewPanel), new WeakReference<>(viewer)));
        notifyOpenWaiters();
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
        final Class<?> controllerClass = type(context.loader(), APP_CONTROLLER_CLASS);
        final Object controller =
                NativePhysicsSimulatorBridge.getStaticField(controllerClass, APP_CONTROLLER_SINGLETON_FIELD);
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
        return EditorHostThread.dispatch(OPERATION_PLAYLISTS, () -> {
            final ViewerWindow window = ViewerWindow.find();
            final Object settings = sceneBlendingSettings(window);
            if (settings == null) {
                return new PhysicsSimulatorService.PlaylistCatalog(false, false, "", "", List.of(), List.of());
            }
            return catalogOf(settings);
        });
    }

    /** Mutates playlists or scene groups of the linked animation document. */
    static PhysicsSimulatorService.PlaylistCatalog managePlaylists(
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(OPERATION_MANAGE_PLAYLISTS, () -> {
            final ViewerWindow window = ViewerWindow.find();
            final Object settings = sceneBlendingSettings(window);
            if (settings == null) {
                throw new UnsupportedOperationException(ERR_NO_ANIMATION);
            }
            applyPlaylistMutation(window, settings, request);
            return catalogOf(settings);
        });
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
            selectPlaylist(window, request.selectedPlaylistId());
        }
        if (request.selectedSceneItem() != null && !request.selectedSceneItem().isBlank()) {
            selectSceneGroup(window, request.selectedSceneItem());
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

    private static void selectPlaylist(final ViewerWindow window, final String playlistId) {
        final Object settings = sceneBlendingSettings(window);
        if (settings == null) {
            throw new UnsupportedOperationException(ERR_NO_ANIMATION);
        }
        for (final Object playlist : asList(invoke(settings, PLAYLISTS_GETTER))) {
            if (playlist != null && playlistId.equals(guidText(invoke(playlist, PLAYLIST_GUID_GETTER)))) {
                invoke(settings, SELECTED_PLAYLIST_SETTER, invoke(playlist, PLAYLIST_GUID_GETTER));
                return;
            }
        }
        throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
    }

    private static void selectSceneGroup(final ViewerWindow window, final String sceneGroupId) {
        final Object settings = sceneBlendingSettings(window);
        if (settings == null) {
            throw new UnsupportedOperationException(ERR_NO_ANIMATION);
        }
        for (final Object sceneGroup : asList(invoke(settings, SCENE_GROUPS_GETTER))) {
            if (sceneGroup != null && sceneGroupId.equals(guidText(invoke(sceneGroup, PLAYLIST_GUID_GETTER)))) {
                invoke(settings, SELECTED_SCENE_GROUP_SETTER, invoke(sceneGroup, PLAYLIST_GUID_GETTER));
                return;
            }
        }
        throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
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
     * Triggers the simulator random-pose menu item resolved from the host message bundle.
     * Fails closed with {@link UnsupportedOperationException} when the menu item is absent.
     */
    static void triggerRandomPose(final ViewerWindow window) {
        if (window == null || window.viewer() == null) {
            throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
        }
        clickMenuItem(window, RANDOM_POSE_LABEL_KEY);
    }

    /** Clicks the simulator menu item whose localized label matches the requested host key. */
    private static void clickMenuItem(final ViewerWindow window, final String labelKey) {
        final String label = localizedLabel(window.viewer().getClass().getClassLoader(), labelKey);
        final Object menuBar = ReflectAccess.tryInvokeZeroArg(window.viewer(), VIEWER_MENU_BAR_GETTER);
        final JMenuItem item = findMenuItem(menuBar, label);
        if (item == null) {
            throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
        }
        item.doClick();
    }

    private static JMenuItem findMenuItem(final Object menuBar, final String label) {
        if (menuBar == null) {
            return null;
        }
        final Object swingMenuBar = ReflectAccess.tryInvokeZeroArg(menuBar, "getJMenuBar");
        if (!(swingMenuBar instanceof javax.swing.JMenuBar bar)) {
            return null;
        }
        for (int menuIndex = 0; menuIndex < bar.getMenuCount(); menuIndex++) {
            final javax.swing.JMenu menu = bar.getMenu(menuIndex);
            if (menu == null) {
                continue;
            }
            for (int itemIndex = 0; itemIndex < menu.getItemCount(); itemIndex++) {
                final JMenuItem item = menu.getItem(itemIndex);
                if (item != null && label != null && label.equals(item.getText())) {
                    return item;
                }
            }
        }
        return null;
    }

    private static String localizedLabel(final ClassLoader loader, final String key) {
        try {
            final Object bundle = NativePhysicsSimulatorBridge.getStaticField(
                    type(loader, MESSAGE_BUNDLE_CLASS), MESSAGE_BUNDLE_INSTANCE_FIELD);
            final Object text = invoke(bundle, MESSAGE_BUNDLE_LOOKUP, key, new String[0]);
            return text instanceof String resolved ? resolved : key;
        } catch (RuntimeException | LinkageError failure) {
            return key;
        }
    }

    private static void applyPlaylistMutation(
            final ViewerWindow window,
            final Object settings,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final List<Object> playlists = mutableList(invoke(settings, PLAYLISTS_GETTER));
        final List<Object> sceneGroups = mutableList(invoke(settings, SCENE_GROUPS_GETTER));
        final ClassLoader loader = window.viewer().getClass().getClassLoader();
        switch (request.action()) {
            case CREATE_PLAYLIST -> playlists.add(newNamed(loader, PLAYLIST_CLASS, request.name()));
            case CREATE_SCENE_GROUP -> sceneGroups.add(newNamed(loader, SCENE_GROUP_CLASS, request.name()));
            case RENAME_PLAYLIST -> rename(playlists, request, PLAYLIST_GUID_GETTER);
            case RENAME_SCENE_GROUP -> rename(sceneGroups, request, PLAYLIST_GUID_GETTER);
            case DUPLICATE_PLAYLIST -> duplicate(loader, playlists, request);
            case DELETE_PLAYLIST -> remove(playlists, request.targetId());
            case DELETE_SCENE_GROUP -> remove(sceneGroups, request.targetId());
            case SELECT_PLAYLIST ->
                select(playlists, settings, request, SELECTED_PLAYLIST_SETTER, PLAYLIST_GUID_GETTER);
            case SELECT_SCENE_GROUP ->
                select(sceneGroups, settings, request, SELECTED_SCENE_GROUP_SETTER, PLAYLIST_GUID_GETTER);
            case ADD_PLAYLIST_ITEM -> addPlaylistItem(loader, playlists, request);
            case REMOVE_PLAYLIST_ITEM -> removePlaylistItem(playlists, request);
        }
    }

    private static List<Object> mutableList(final Object value) {
        if (!(value instanceof List<?> list)) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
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

    private static Object newNamed(final ClassLoader loader, final String className, final String name) {
        final Class<?> type = type(loader, className);
        return newInstance(type, new Class<?>[] {String.class}, name == null ? "" : name);
    }

    private static void rename(
            final List<Object> entries,
            final PhysicsSimulatorService.PlaylistMutationRequest request,
            final String guidGetter) {
        final Object entry = findById(entries, request.targetId(), guidGetter);
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        invoke(entry, PLAYLIST_NAME_SETTER, request.newName());
    }

    private static void duplicate(
            final ClassLoader loader,
            final List<Object> playlists,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object source = findById(playlists, request.targetId(), PLAYLIST_GUID_GETTER);
        if (source == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final Object copy = newNamed(loader, PLAYLIST_CLASS, request.newName());
        final Object items = invoke(source, PLAYLIST_ITEMS_GETTER);
        if (items != null) {
            invoke(copy, PLAYLIST_ITEMS_SETTER, items);
        }
        playlists.add(copy);
    }

    private static void remove(final List<Object> entries, final String targetId) {
        final Object entry = findById(entries, targetId, PLAYLIST_GUID_GETTER);
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        entries.remove(entry);
    }

    private static void select(
            final List<Object> entries,
            final Object settings,
            final PhysicsSimulatorService.PlaylistMutationRequest request,
            final String setter,
            final String guidGetter) {
        final Object entry = findById(entries, request.targetId(), guidGetter);
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        invoke(settings, setter, invoke(entry, guidGetter));
    }

    private static void addPlaylistItem(
            final ClassLoader loader,
            final List<Object> playlists,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object playlist = findById(playlists, request.targetId(), PLAYLIST_GUID_GETTER);
        if (playlist == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final Object item = newInstance(
                type(loader, PLAYLIST_ITEM_CLASS),
                new Class<?>[] {type(loader, GUID_CLASS)},
                newInstance(type(loader, GUID_CLASS), new Class<?>[0]));
        mutableList(invoke(playlist, PLAYLIST_ITEMS_GETTER)).add(item);
    }

    private static void removePlaylistItem(
            final List<Object> playlists, final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object playlist = findById(playlists, request.targetId(), PLAYLIST_GUID_GETTER);
        if (playlist == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final List<Object> items = mutableList(invoke(playlist, PLAYLIST_ITEMS_GETTER));
        if (request.itemIndex() < 0 || request.itemIndex() >= items.size()) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        items.remove(request.itemIndex());
    }

    private static Object findById(final List<Object> entries, final String targetId, final String guidGetter) {
        for (final Object entry : entries) {
            if (entry != null && targetId.equals(guidText(invoke(entry, guidGetter)))) {
                return entry;
            }
        }
        return null;
    }

    private static PhysicsSimulatorService.PlaylistCatalog catalogOf(final Object settings) {
        final List<PhysicsSimulatorService.PlaylistEntry> playlists = new ArrayList<>();
        for (final Object playlist : asList(invoke(settings, PLAYLISTS_GETTER))) {
            if (playlist == null) {
                continue;
            }
            playlists.add(new PhysicsSimulatorService.PlaylistEntry(
                    guidText(invoke(playlist, PLAYLIST_GUID_GETTER)), nameOf(playlist), List.of()));
        }
        final List<PhysicsSimulatorService.SceneGroupEntry> sceneGroups = new ArrayList<>();
        for (final Object sceneGroup : asList(invoke(settings, SCENE_GROUPS_GETTER))) {
            if (sceneGroup == null) {
                continue;
            }
            sceneGroups.add(new PhysicsSimulatorService.SceneGroupEntry(
                    guidText(invoke(sceneGroup, PLAYLIST_GUID_GETTER)), nameOf(sceneGroup), List.of()));
        }
        return new PhysicsSimulatorService.PlaylistCatalog(
                true,
                true,
                guidText(invoke(settings, SELECTED_PLAYLIST_GETTER)),
                guidText(invoke(settings, SELECTED_SCENE_GROUP_GETTER)),
                playlists,
                sceneGroups);
    }

    private static String nameOf(final Object entry) {
        final Object name = invoke(entry, PLAYLIST_NAME_GETTER);
        return name instanceof String text ? text : "";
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
        final Object settings = sceneBlendingSettings(window);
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
                settings == null ? "" : guidText(invoke(settings, SELECTED_PLAYLIST_GETTER)),
                settings == null ? "" : guidText(invoke(settings, SELECTED_SCENE_GROUP_GETTER)));
    }

    private static boolean readPlayingState(final Object viewerState) {
        if (viewerState == null) {
            return false;
        }
        return readBoolean(ReflectAccess.tryInvokeZeroArg(viewerState, FLAG_PLAYING_GETTER), false);
    }

    private static PhysicsSimulatorService.FadeType readFadeType(final Object viewer) {
        final Object combo = ReflectAccess.tryInvokeZeroArg(viewer, VIEWER_FADE_TYPE_GETTER);
        if (combo == null) {
            return PhysicsSimulatorService.FadeType.NONE;
        }
        return fadeTypeOf(readInt(ReflectAccess.tryInvokeZeroArg(combo, COMBO_SELECTED_INDEX_READ), FADE_INDEX_NONE));
    }

    private static PhysicsSimulatorService.FadeType fadeTypeOf(final int index) {
        return switch (index) {
            case FADE_INDEX_LINEAR -> PhysicsSimulatorService.FadeType.LINEAR;
            case FADE_INDEX_EASE -> PhysicsSimulatorService.FadeType.EASE;
            default -> PhysicsSimulatorService.FadeType.NONE;
        };
    }

    private static int readSlidableInt(final Object viewer, final String getter, final int fallback) {
        final Object slidable = ReflectAccess.tryInvokeZeroArg(viewer, getter);
        if (slidable == null) {
            return fallback;
        }
        return readInt(ReflectAccess.tryInvokeZeroArg(slidable, SLIDABLE_VALUE_READ), fallback);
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
        return dialog != null
                && OUTPUT_SETTINGS_DIALOG_CLASS_SUFFIX.equals(dialog.getClass().getName());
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
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Object resolved = Enum.valueOf(
                (Class<? extends Enum>) type(loader, TRACK_CURSOR_TYPE_CLASS), constant.toUpperCase(Locale.ROOT));
        return resolved;
    }

    private static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = ReflectAccess.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        if (value instanceof String text) {
            return text;
        }
        return rawGuid.toString();
    }

    private static Object sceneBlendingSettings(final ViewerWindow window) {
        if (window == null) {
            return null;
        }
        final Object viewerState = invoke(window.viewer(), VIEWER_STATE_GETTER);
        if (viewerState == null) {
            return null;
        }
        final Object animationFile = invoke(viewerState, ANIMATION_FILE_GETTER);
        if (animationFile == null) {
            return null;
        }
        final Object animation = invoke(animationFile, ANIMATION_GETTER);
        return animation == null ? null : invoke(animation, SCENE_BLENDING_GETTER);
    }

    private static void repaintCanvas(final NativePhysicsSimulatorBridge.HostContext context) {
        final Object pack = invoke(context.app(), COMPLETE_PACK_GETTER);
        if (pack == null) {
            return;
        }
        final Method repaint = ReflectAccess.findMethod(pack.getClass(), REPAINT_CANVAS, boolean.class);
        if (repaint == null) {
            return;
        }
        try {
            repaint.invoke(pack, Boolean.FALSE);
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
                final Object component = ReflectAccess.tryInvokeZeroArg(panel, COMPONENT_SWING_GETTER);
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
            final Object dialogWrapper = ReflectAccess.tryInvokeZeroArg(owner, VIEWER_DIALOG_WRAPPER_GETTER);
            final Object cWindow = dialogWrapper == null
                    ? null
                    : ReflectAccess.tryInvokeZeroArg(dialogWrapper, DIALOG_WINDOW_WRAPPER_GETTER);
            final Object swingWindow =
                    cWindow == null ? null : ReflectAccess.tryInvokeZeroArg(cWindow, WINDOW_SWING_GETTER);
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
