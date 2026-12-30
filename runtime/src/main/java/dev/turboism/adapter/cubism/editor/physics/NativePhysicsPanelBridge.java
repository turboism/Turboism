package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.getField;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.ui.context.PhysicsTableContextMenuHook;
import java.awt.Component;
import java.awt.Window;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/**
 * Coordinates live {@code ViewerPhysicsUI} table refreshes and context-menu hook attachment for
 * {@link NativePhysicsWindowController}.
 */
final class NativePhysicsPanelBridge {

    private static final String VIEWER_DIALOG_WRAPPER_GETTER = hostSymbol("viewerDialogWrapperGetter");
    private static final String DIALOG_WINDOW_WRAPPER_GETTER = hostSymbol("dialogWindowWrapperGetter");
    private static final String WINDOW_SWING_GETTER = hostSymbol("cFrame.getJWindow");
    private static final String COMPONENT_SWING_GETTER = hostSymbol("cWidget.getJComponent");
    private static final String VIEWER_PANEL_GETTER = hostSymbol("viewerPanelGetter");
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

    private NativePhysicsPanelBridge() {}

    static void attachContextMenusAsync(final Object viewer, final Supplier<String> selectedGroupIdSupplier) {
        final Runnable attachAction = () -> attachContextMenus(viewer, selectedGroupIdSupplier);
        if (SwingUtilities.isEventDispatchThread()) {
            attachAction.run();
        } else {
            SwingUtilities.invokeLater(attachAction);
        }
    }

    static void attachContextMenus(final Object viewer, final Supplier<String> selectedGroupIdSupplier) {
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
            if (outputTable instanceof JTable swingOutputTable) {
                PhysicsTableContextMenuHook.attach(
                        swingOutputTable, ContextMenuRegistry.Location.PHYSICS_OUTPUT_TABLE, selectedGroupIdSupplier);
            }
            final Object pendulumContainer = readFieldOrNull(physicsPanel, VIEWER_PHYSICS_PENDULUM_PANEL_FIELD);
            final Object pendulumTablePanel = pendulumContainer == null
                    ? null
                    : readFieldOrNull(pendulumContainer, VIEWER_PHYSICS_PENDULUM_TABLE_PANEL_FIELD);
            final Object pendulumTable =
                    pendulumTablePanel == null ? null : readFieldOrNull(pendulumTablePanel, VIEWER_PHYSICS_TABLE_FIELD);
            if (pendulumTable instanceof JTable swingPendulumTable) {
                PhysicsTableContextMenuHook.attach(
                        swingPendulumTable,
                        ContextMenuRegistry.Location.PHYSICS_PENDULUM_TABLE,
                        selectedGroupIdSupplier);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    DIAGNOSTIC_COMPONENT, ATTACH_CONTEXT_MENU_FAILED_MESSAGE, failure);
        }
    }

    static void refreshOpenPhysicsPanel(final Supplier<Object> viewerFinder, final Consumer<Object> panelRefresher) {
        Objects.requireNonNull(viewerFinder, "viewerFinder");
        Objects.requireNonNull(panelRefresher, "panelRefresher");
        final Runnable refreshAction = () -> {
            try {
                final Object viewer = viewerFinder.get();
                if (viewer == null) {
                    return;
                }
                panelRefresher.accept(viewer);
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

    static void refreshPhysicsPanel(final Object viewer) {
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

    private static Object readFieldOrNull(final Object target, final String fieldName) {
        try {
            return getField(target, fieldName);
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    /** Weakly tracks a simulator preview panel and its owning {@code ViewerUI_Main} controller. */
    record RegisteredViewer(WeakReference<Object> previewPanel, WeakReference<Object> viewer) {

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
}
