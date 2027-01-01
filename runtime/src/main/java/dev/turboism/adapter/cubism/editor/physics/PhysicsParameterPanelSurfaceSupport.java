package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_GET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_SET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_VBOX_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REPAINT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REVALIDATE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_BACKGROUND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_OPAQUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_SPACING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.DIAGNOSTIC_COMPONENT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.OUTER_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.ROW_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.newInsets;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.readParameterIds;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.toCColor;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PARAMETER_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PanelEventBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.Color;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;

/**
 * Composable lifecycle, error-throttled refresh, model-cache synchronization, and {@code CVBox}
 * container factory support shared by {@link NativePhysicsParameterOverview} and
 * {@link NativePhysicsParameterPanelSurface}.
 */
final class PhysicsParameterPanelSurfaceSupport {

    private final RefreshGuard refreshGuard = new RefreshGuard();
    private final ModelCache modelCache = new ModelCache();

    @FunctionalInterface
    interface CheckedRunnable {
        void run() throws Exception;
    }

    @FunctionalInterface
    interface CheckedSupplier<T> {
        T get() throws Exception;
    }

    static void clearTopSlotOnEdt(
            final Object borderPane, final Object expectedRoot, final String failureLogMessage) {
        if (borderPane == null || expectedRoot == null) {
            return;
        }
        try {
            if (invoke(borderPane, BORDER_PANE_GET_TOP) == expectedRoot) {
                invoke(borderPane, BORDER_PANE_SET_TOP, (Object) null);
                invoke(borderPane, C_WIDGET_REVALIDATE);
                invoke(borderPane, C_WIDGET_REPAINT);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, failureLogMessage, failure);
        }
    }

    static Object createRootBox(final ClassLoader loader, final Color outerBackground) {
        return createStyledBox(loader, outerBackground, OUTER_PADDING, OUTER_PADDING, SECTION_GAP);
    }

    static Object createSectionBox(final ClassLoader loader, final Color background) {
        return createStyledBox(loader, background, SECTION_PADDING_Y, SECTION_PADDING_X, ROW_GAP);
    }

    private static Object createStyledBox(
            final ClassLoader loader,
            final Color background,
            final int paddingY,
            final int paddingX,
            final int spacing) {
        final Object box = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(box, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(box, C_WIDGET_SET_BACKGROUND, toCColor(loader, background));
        invoke(box, C_WIDGET_SET_PADDING, newInsets(loader, paddingY, paddingX, paddingY, paddingX));
        invoke(box, C_WIDGET_SET_SPACING, Integer.valueOf(spacing));
        return box;
    }

    void runSafely(
            final BooleanSupplier skipCondition, final CheckedRunnable action, final String failureLogMessage) {
        refreshGuard.runSafely(skipCondition, action, failureLogMessage);
    }

    boolean prepareAndSyncModel(
            final PanelEventBridge eventBridge,
            final CheckedSupplier<Object> fallbackComponentSupplier,
            final BooleanSupplier activeCheck,
            final CheckedSupplier<Object> modelSupplier,
            final Runnable onModelChanged)
            throws Exception {
        return modelCache.prepareAndSync(
                eventBridge, fallbackComponentSupplier, activeCheck, modelSupplier, onModelChanged);
    }

    Object settingsSet() {
        return modelCache.settingsSet();
    }

    Object parameterSet() {
        return modelCache.parameterSet();
    }

    Map<String, String> parameterIdsByGuid() {
        return modelCache.parameterIdsByGuid();
    }

    RefreshGuard refreshGuard() {
        return refreshGuard;
    }

    ModelCache modelCache() {
        return modelCache;
    }

    static final class RefreshGuard {
        private boolean failureReported;

        void runSafely(
                final BooleanSupplier skipCondition, final CheckedRunnable action, final String failureLogMessage) {
            if (skipCondition.getAsBoolean()) {
                return;
            }
            try {
                action.run();
                failureReported = false;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (!failureReported) {
                    failureReported = true;
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            DIAGNOSTIC_COMPONENT, failureLogMessage, failure);
                }
            }
        }

        boolean isFailureReported() {
            return failureReported;
        }
    }

    static final class ModelCache {
        private Object cachedModel;
        private Object settingsSet;
        private Object parameterSet;
        private Map<String, String> parameterIdsByGuid = Map.of();

        boolean prepareAndSync(
                final PanelEventBridge eventBridge,
                final CheckedSupplier<Object> fallbackComponentSupplier,
                final BooleanSupplier activeCheck,
                final CheckedSupplier<Object> modelSupplier,
                final Runnable onModelChanged)
                throws Exception {
            if (!SwingUtilities.isEventDispatchThread()) {
                return false;
            }
            final Object observedComponent = eventBridge.observedComponent() != null
                    ? eventBridge.observedComponent()
                    : fallbackComponentSupplier.get();
            if (!eventBridge.checkDisplayable(observedComponent)) {
                return false;
            }
            if (activeCheck != null && !activeCheck.getAsBoolean()) {
                return false;
            }
            final Object model = modelSupplier.get();
            if (model == null) {
                return false;
            }
            if (model != cachedModel) {
                cachedModel = model;
                final Object source = invoke(model, GET_SOURCE);
                settingsSet = source == null ? null : invoke(source, PHYSICS_SETTINGS_SET_GETTER);
                parameterSet = invoke(model, PARAMETER_SET_GETTER);
                parameterIdsByGuid = readParameterIds(parameterSet);
                if (onModelChanged != null) {
                    onModelChanged.run();
                }
            }
            return true;
        }

        Object cachedModel() {
            return cachedModel;
        }

        Object settingsSet() {
            return settingsSet;
        }

        Object parameterSet() {
            return parameterSet;
        }

        Map<String, String> parameterIdsByGuid() {
            return parameterIdsByGuid;
        }
    }
}
