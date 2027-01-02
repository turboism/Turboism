package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.Color;
import java.awt.Point;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JScrollPane;

/**
 * Resolves reviewed atlas-editor host members once via {@link HostTableHandleBinder} so runtime callbacks
 * read overlay geometry, drag state, and camera viewports with exact contract verification.
 */
final class AtlasInteractiveRenderHostAccess {

    private static final Color LEGACY_FILL_COLOR = new Color(AtlasInteractiveRenderTarget.LEGACY_FILL_ARGB, true);
    private static final Color LEGACY_STROKE_COLOR = new Color(AtlasInteractiveRenderTarget.LEGACY_STROKE_ARGB, true);

    private final Class<?> editLayerClass;
    private final MethodHandle drawDataShapesGetter;
    private final MethodHandle texRelocModelGetter;
    private final MethodHandle dataModelFillColorGetter;
    private final MethodHandle dataModelStrokeColorGetter;
    private final MethodHandle colorJColorGetter;
    private final Color defaultFillColor;
    private final Color defaultStrokeColor;

    private final MethodHandle eventDraggingGetter;
    private final MethodHandle cameraScrollPaneGetter;
    private final MethodHandle cameraViewportCanvasGetter;
    private final MethodHandle viewportSetZoom;

    AtlasInteractiveRenderHostAccess(final ClassLoader loader, final AtlasInteractiveRenderTarget target)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(target, "target");

        final AtlasInteractiveRenderTarget.Generation gen = target.generation();
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forVersion("atlas-interactive-render", target.version(), loader);
        this.editLayerClass = binder.loadClass("editLayer");
        final Class<?> cameraClass = binder.optionalClass("camera") != null
                ? binder.loadClass("camera")
                : HostTableHandleBinder.forLoader("atlas-interactive-render", loader)
                        .loadClass("camera");

        this.drawDataShapesGetter =
                binder.getter(editLayerClass, "drawDataShapes", MethodType.methodType(ArrayList.class, Object.class));
        this.eventDraggingGetter = binder.getter("eventDragging", MethodType.methodType(boolean.class, Object.class));
        this.cameraScrollPaneGetter =
                binder.virtual(cameraClass, "cameraScrollPane", MethodType.methodType(JScrollPane.class, Object.class));
        this.cameraViewportCanvasGetter = binder.virtual(
                cameraClass, "cameraViewportCanvas", MethodType.methodType(JComponent.class, Object.class));
        this.viewportSetZoom = binder.virtual(
                "viewportSetZoom", MethodType.methodType(double.class, Object.class, Point.class, double.class));

        if (gen.staticOverlayColors()) {
            this.texRelocModelGetter = null;
            this.dataModelFillColorGetter = null;
            this.dataModelStrokeColorGetter = null;
            this.colorJColorGetter = null;
            this.defaultFillColor = LEGACY_FILL_COLOR;
            this.defaultStrokeColor = LEGACY_STROKE_COLOR;
        } else {
            this.texRelocModelGetter = binder.optionalGetter(
                    editLayerClass, "texRelocModel", MethodType.methodType(Object.class, Object.class));
            this.dataModelFillColorGetter =
                    binder.optionalVirtual("dataModelFillColor", MethodType.methodType(Object.class, Object.class));
            this.dataModelStrokeColorGetter =
                    binder.optionalVirtual("dataModelStrokeColor", MethodType.methodType(Object.class, Object.class));
            this.colorJColorGetter = binder.virtual("colorGetJColor", MethodType.methodType(Color.class, Object.class));

            try {
                final Object companion =
                        binder.optionalField("dataModelCompanion").get(null);
                final MethodHandle companionFill =
                        binder.optionalVirtual("companionFillColor", MethodType.methodType(Object.class, Object.class));
                final MethodHandle companionStroke = binder.optionalVirtual(
                        "companionStrokeColor", MethodType.methodType(Object.class, Object.class));
                this.defaultFillColor = toJColor(companionFill.invoke(companion));
                this.defaultStrokeColor = toJColor(companionStroke.invoke(companion));
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
                throw new IllegalStateException("unable to resolve default atlas overlay colors", t);
            }
        }
    }

    boolean isEditLayer(final Object candidate) {
        return editLayerClass.isInstance(candidate);
    }

    ArrayList<?> drawDataShapes(final Object layer) {
        try {
            return (ArrayList<?>) drawDataShapesGetter.invoke(layer);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return null;
        }
    }

    Color fillColor(final Object layer) {
        if (texRelocModelGetter == null) {
            return defaultFillColor;
        }
        try {
            final Object model = texRelocModelGetter.invoke(layer);
            if (model == null) {
                return defaultFillColor;
            }
            final Color color = toJColor(dataModelFillColorGetter.invoke(model));
            return color != null ? color : defaultFillColor;
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return defaultFillColor;
        }
    }

    Color strokeColor(final Object layer) {
        if (texRelocModelGetter == null) {
            return defaultStrokeColor;
        }
        try {
            final Object model = texRelocModelGetter.invoke(layer);
            if (model == null) {
                return defaultStrokeColor;
            }
            final Color color = toJColor(dataModelStrokeColorGetter.invoke(model));
            return color != null ? color : defaultStrokeColor;
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return defaultStrokeColor;
        }
    }

    boolean isEventDragging(final Object layerUpdateEvent) {
        try {
            return (boolean) eventDraggingGetter.invoke(layerUpdateEvent);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    JScrollPane cameraScrollPane(final Object cameraPanel) {
        try {
            return (JScrollPane) cameraScrollPaneGetter.invoke(cameraPanel);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return null;
        }
    }

    JComponent cameraViewportCanvas(final Object cameraPanel) {
        try {
            return (JComponent) cameraViewportCanvasGetter.invoke(cameraPanel);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return null;
        }
    }

    void applyCameraZoom(final Object cameraPanel, final Point anchor, final double zoom) {
        try {
            final Object viewportCanvas = cameraViewportCanvasGetter.invoke(cameraPanel);
            if (viewportCanvas != null && anchor != null) {
                viewportSetZoom.invoke(viewportCanvas, anchor, zoom);
            }
            final JScrollPane scrollPane =
                    cameraScrollPaneGetter.invoke(cameraPanel) instanceof JScrollPane sp ? sp : null;
            if (scrollPane != null) {
                scrollPane.repaint();
            }
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
        }
    }

    private Color toJColor(final Object cColor) throws Throwable {
        if (cColor == null) {
            return null;
        }
        return (Color) colorJColorGetter.invoke(cColor);
    }
}
