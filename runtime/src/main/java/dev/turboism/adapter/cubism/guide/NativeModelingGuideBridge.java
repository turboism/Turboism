package dev.turboism.adapter.cubism.guide;

import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.coordinate;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.drawLine;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.floatValue;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.guideId;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.invoke;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.newPoint;
import static dev.turboism.adapter.cubism.guide.NativeModelingGuideReflectionOps.newVector;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.guide.ModelingGuideGeometry.Line;
import dev.turboism.adapter.cubism.guide.ModelingGuideGeometry.Point;
import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState.GuideMetadata;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Fail-closed static bridge consumed only by the exact modeling-guide transformer. */
public final class NativeModelingGuideBridge {

    private static final String OWNER_VIEW_GETTER = hostSymbol("modelingGuide.ownerViewGetter");
    private static final String GUIDE_GUID_GETTER = hostSymbol("modelingGuide.guideGuidGetter");
    private static final String GUIDE_GUID_VALUE_METHOD = hostSymbol("modelingGuide.guideGuidValueMethod");
    private static final String GUIDE_TYPE_GETTER = hostSymbol("modelingGuide.guideTypeGetter");
    private static final String GUIDE_POSITION_GETTER = hostSymbol("modelingGuide.guidePositionGetter");
    private static final String GUIDES_GETTER = hostSymbol("modelingGuide.guidesGetter");
    private static final String GUIDE_LIST_GETTER = hostSymbol("modelingGuide.guideListGetter");
    private static final String MODEL_GETTER = hostSymbol("modelingGuide.modelGetter");
    private static final String MODEL_SOURCE_GETTER = hostSymbol("modelingGuide.modelSourceGetter");
    private static final String MODEL_SOURCE_GUID_GETTER = hostSymbol("modelingGuide.modelSourceGuidGetter");
    private static final String CANVAS_GETTER = hostSymbol("modelingGuide.canvasGetter");
    private static final String CANVAS_WIDTH_GETTER = hostSymbol("modelingGuide.canvasWidthGetter");
    private static final String CANVAS_HEIGHT_GETTER = hostSymbol("modelingGuide.canvasHeightGetter");
    private static final String COMPLETE_PACK_GETTER = hostSymbol("modelingGuide.completePackGetter");
    private static final String VIEW_AREA_GETTER = hostSymbol("modelingGuide.viewAreaGetter");
    private static final String VIEWPORT_GETTER = hostSymbol("modelingGuide.viewportGetter");
    private static final String MAIN_PANEL_GETTER = hostSymbol("modelingGuide.mainPanelGetter");
    private static final String PANEL_RECT_GETTER = hostSymbol("modelingGuide.panelRectGetter");
    private static final String CAMERA_GETTER = hostSymbol("modelingGuide.cameraGetter");
    private static final String CAMERA_SCALE_GETTER = hostSymbol("modelingGuide.cameraScaleGetter");
    private static final String TO_COMPONENT_METHOD = hostSymbol("modelingGuide.toComponentMethod");
    private static final String TO_DOCUMENT_METHOD = hostSymbol("modelingGuide.toDocumentMethod");
    private static final String SNAP_GUIDES_GETTER = hostSymbol("modelingGuide.snapGuideGuidsGetter");
    private static final String SNAP_TO_GUIDE_GETTER = hostSymbol("modelingGuide.snapToGuideGetter");
    private static final String VISIBLE_GUIDE_GETTER = hostSymbol("modelingGuide.visibleGuideGetter");
    private static final String VECTOR_X_GETTER = hostSymbol("modelingGuide.vectorXGetter");
    private static final String VECTOR_Y_GETTER = hostSymbol("modelingGuide.vectorYGetter");
    private static final String VECTOR_X_SETTER = hostSymbol("modelingGuide.vectorXSetter");
    private static final String VECTOR_Y_SETTER = hostSymbol("modelingGuide.vectorYSetter");
    private static final String REPAINT_METHOD = hostSymbol("modelingGuide.repaintMethod");
    private static final String DRAW_LINE_METHOD = hostSymbol("modelingGuide.drawLineMethod");
    private static final String SELECTED_GUIDES_GETTER = hostSymbol("modelingGuide.selectedGuideGuidsGetter");
    private static final String MOUSE_EVENT = hostSymbol("mouseEvent");
    private static final String COMPONENT_POINT = hostSymbol("componentPoint");
    private static final String SAFE_PLANE_GETTER = hostSymbol("modelingGuide.safePlaneGetter");

    private static final String RECT_X_GETTER = "getX";
    private static final String RECT_Y_GETTER = "getY";
    private static final String RECT_WIDTH_GETTER = "getW";
    private static final String RECT_HEIGHT_GETTER = "getH";
    private static final String PANEL_RECT_HEIGHT_GETTER = "getH";
    private static final int ORIGIN = 0;
    private static final float SNAP_THRESHOLD_CAMERA_SCALE = 2.0f;
    private static final float HANDLE_RADIUS_PIXELS = 9.0f;
    private static final float HANDLE_HIT_PADDING = 4.0f;
    private static final float MARKER_WIDTH = 2.0f;

    private static final Object GESTURE_LOCK = new Object();
    private static volatile ModelingGuideHostProfile profile;
    private static volatile RuntimeModelingGuideState state;
    private static volatile Object currentView;
    private static volatile boolean installed;
    private static volatile List<GuideHandle> handles = List.of();
    private static volatile GuideDrag drag;
    private static volatile Object consumedView;

    private NativeModelingGuideBridge() {}

    /** Binds the bridge to the reviewed profile and shared guide state. */
    public static void install(final ModelingGuideHostProfile hostProfile, final RuntimeModelingGuideState guideState) {
        profile = hostProfile;
        state = guideState;
        currentView = null;
        synchronized (GESTURE_LOCK) {
            handles = List.of();
            drag = null;
            consumedView = null;
        }
        installed = true;
    }

    /** Unbinds the bridge and clears every session-scoped guide state. */
    public static void uninstall() {
        installed = false;
        final RuntimeModelingGuideState previous = state;
        profile = null;
        state = null;
        currentView = null;
        synchronized (GESTURE_LOCK) {
            handles = List.of();
            drag = null;
            consumedView = null;
        }
        if (previous != null) {
            previous.resetSession();
        }
    }

    /** Reports whether the native bridge is bound. */
    public static boolean installed() {
        return installed;
    }

    /** Records the modeling view initialized by the native draw implementation. */
    public static void contextAttached(final Object owner) {
        if (!installed || owner == null) {
            return;
        }
        try {
            final Object view = invoke(owner, OWNER_VIEW_GETTER);
            if (view != null) {
                currentView = view;
                updateContext(view);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A missing view chain leaves the bridge inert without touching the host.
        }
    }

    /** Refreshes the cached guide snapshot before each native guide render pass. */
    public static void beforeGuidePass(final Object owner) {
        if (!installed || owner == null) {
            return;
        }
        synchronized (GESTURE_LOCK) {
            handles = List.of();
        }
        try {
            final Object view = invoke(owner, OWNER_VIEW_GETTER);
            if (view != null) {
                currentView = view;
                updateContext(view);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Keep the previous snapshot; rendering still uses native behavior.
        }
    }

    /**
     * Replaces one native guide line draw with the rotated line when the guide owns an angle override.
     *
     * <p>Stack order from the woven call site is drawer, start, end, color, width, depth, flags,
     * defaults, owner, guide.</p>
     */
    @SuppressWarnings("unused")
    public static void guideLineDraw(
            final Object drawer,
            final Object start,
            final Object end,
            final Object color,
            final float width,
            final float depth,
            final int flags,
            final Object defaults,
            final Object owner,
            final Object guide) {
        if (drawer == null || start == null || end == null || guide == null) {
            return;
        }
        boolean drawn = false;
        Line line = null;
        boolean activeHandle = false;
        String handleModelId = null;
        String handleGuideId = null;
        Object view = null;
        try {
            if (installed && owner != null) {
                view = invoke(owner, OWNER_VIEW_GETTER);
                if (view != null) {
                    final String modelId = modelId(view);
                    final GuideOrientation orientation = orientationOf(invoke(guide, GUIDE_TYPE_GETTER));
                    final float position = floatValue(guide, GUIDE_POSITION_GETTER);
                    final Object guidObject = invoke(guide, GUIDE_GUID_GETTER);
                    final String currentGuideId = guideId(guide);
                    final float angle = angleFor(modelId, currentGuideId, orientation);
                    final boolean rotated = modelId != null
                            && !sameAngle(angle, ModelingGuideGeometry.defaultAngleDegrees(orientation));
                    activeHandle = isActiveHandleGuide(view, currentGuideId, guidObject);
                    if (rotated || activeHandle) {
                        final float[] canvas = canvasSize(view);
                        final Point[] bounds = viewportBounds(view);
                        if (canvas != null && bounds != null) {
                            line = ModelingGuideGeometry.line(orientation, position, angle, canvas[0], canvas[1]);
                            if (rotated) {
                                final ModelingGuideGeometry.Segment segment =
                                        ModelingGuideGeometry.covering(line, bounds[0], bounds[1]);
                                final Object rotatedStart = newVector(
                                        start,
                                        segment.start().x(),
                                        segment.start().y());
                                final Object rotatedEnd = newVector(
                                        start, segment.end().x(), segment.end().y());
                                drawLine(
                                        drawer,
                                        rotatedStart,
                                        rotatedEnd,
                                        color,
                                        width,
                                        depth,
                                        flags,
                                        defaults,
                                        DRAW_LINE_METHOD);
                                drawn = true;
                            }
                            handleModelId = modelId;
                            handleGuideId = currentGuideId;
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Fall through to the original line call below.
        }
        if (!drawn) {
            try {
                drawLine(drawer, start, end, color, width, depth, flags, defaults, DRAW_LINE_METHOD);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Host rendering must never fail because of the guide hook.
            }
        }
        if (activeHandle && line != null && view != null && handleModelId != null && handleGuideId != null) {
            try {
                drawGuideHandle(drawer, start, color, depth, flags, defaults, view, line, handleModelId, handleGuideId);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // A missing handle marker leaves guide rendering and input untouched.
            }
        }
    }

    /** Handles canvas pointer interaction for the selected guide's rotation handle. */
    public static boolean guideAxisInput(final Object view, final Object event) {
        final ModelingGuideHostProfile currentProfile = profile;
        final RuntimeModelingGuideState currentState = state;
        if (!installed || currentProfile == null || currentState == null || view == null || event == null) {
            return false;
        }
        final GuideDrag captured = drag;
        final Object consumed = consumedView;
        try {
            if (!(invoke(event, MOUSE_EVENT) instanceof MouseEvent mouse)) {
                return false;
            }
            final int id = mouse.getID();
            final boolean sameGesture = captured != null && captured.view() == view;
            final boolean sameConsumed = consumed != null && consumed == view;
            if (id == MouseEvent.MOUSE_RELEASED
                    && mouse.getButton() == MouseEvent.BUTTON1
                    && (sameGesture || sameConsumed)) {
                drag = null;
                consumedView = null;
                return true;
            }
            if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_DRAGGED) {
                return false;
            }
            final boolean pressed = id == MouseEvent.MOUSE_PRESSED;
            if (pressed) {
                drag = null;
                consumedView = null;
            } else if (sameConsumed) {
                return true;
            } else if (!sameGesture) {
                return false;
            }
            if (!pressed && sameGesture && captured != null && captured.view() == view) {
                final Object camera = invoke(view, CAMERA_GETTER);
                final Object componentPoint = invoke(event, COMPONENT_POINT);
                final Point target = read(invoke(camera, TO_DOCUMENT_METHOD, componentPoint));
                final double degrees = Math.toDegrees(Math.atan2(
                        target.y() - captured.anchor().y(),
                        target.x() - captured.anchor().x()));
                currentState.storeAngle(captured.modelId(), captured.guideId(), (float) degrees);
                invoke(view, REPAINT_METHOD);
                return true;
            }
            if (!pressed) {
                return false;
            }
            if (mouse.getButton() != MouseEvent.BUTTON1
                    || mouse.isAltDown()
                    || mouse.isControlDown()
                    || mouse.isShiftDown()
                    || mouse.isMetaDown()) {
                return false;
            }
            final Object camera = invoke(view, CAMERA_GETTER);
            if (!Boolean.TRUE.equals(invoke(camera, SAFE_PLANE_GETTER))) {
                return false;
            }
            final List<GuideHandle> currentHandles = handles;
            if (currentHandles.isEmpty()) {
                return false;
            }
            final Object componentPoint = invoke(event, COMPONENT_POINT);
            final Point screen = read(componentPoint);
            final ClassLoader loader = view.getClass().getClassLoader();
            GuideHandle best = null;
            float bestDistance = Float.POSITIVE_INFINITY;
            for (final GuideHandle handle : currentHandles) {
                if (handle.view() != view) {
                    continue;
                }
                final Object documentPoint =
                        newVector(loader, handle.anchor().x(), handle.anchor().y());
                final Point projected = read(invoke(camera, TO_COMPONENT_METHOD, documentPoint));
                final float distance = (float) Math.hypot(screen.x() - projected.x(), screen.y() - projected.y());
                if (distance <= HANDLE_RADIUS_PIXELS + HANDLE_HIT_PADDING && distance < bestDistance) {
                    bestDistance = distance;
                    best = handle;
                }
            }
            if (best == null) {
                return false;
            }
            drag = new GuideDrag(best.view(), best.modelId(), best.guideId(), best.anchor());
            currentView = view;
            updateContext(view);
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return (captured != null && captured.view() == view) || (consumed != null && consumed == view);
        }
    }

    private static boolean isActiveHandleGuide(final Object view, final String guideId, final Object guidObject) {
        try {
            final Object selected = invoke(view, SELECTED_GUIDES_GETTER);
            if (selected instanceof Collection<?> selection && !selection.isEmpty()) {
                return selection.contains(guidObject);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
        final RuntimeModelingGuideState currentState = state;
        if (currentState == null) {
            return false;
        }
        final List<ModelingGuide> snapshot = currentState.snapshot();
        return snapshot.size() == 1 && snapshot.get(0).id().value().equals(guideId);
    }

    private static void drawGuideHandle(
            final Object drawer,
            final Object startVector,
            final Object color,
            final float depth,
            final int flags,
            final Object defaults,
            final Object view,
            final Line line,
            final String modelId,
            final String guideId)
            throws ReflectiveOperationException {
        final Object camera = invoke(view, CAMERA_GETTER);
        final float scale = ((Number) invoke(camera, CAMERA_SCALE_GETTER)).floatValue();
        if (!(scale > 0.0f)) {
            return;
        }
        final float radius = HANDLE_RADIUS_PIXELS / scale;
        final Point anchor = line.anchor();
        final Point[] diamond = {
            new Point(anchor.x() + radius, anchor.y()),
            new Point(anchor.x(), anchor.y() + radius),
            new Point(anchor.x() - radius, anchor.y()),
            new Point(anchor.x(), anchor.y() - radius)
        };
        for (int index = 0; index < diamond.length; index++) {
            final Point from = diamond[index];
            final Point to = diamond[(index + 1) % diamond.length];
            drawLine(
                    drawer,
                    newVector(startVector, from.x(), from.y()),
                    newVector(startVector, to.x(), to.y()),
                    color,
                    MARKER_WIDTH,
                    depth,
                    flags,
                    defaults,
                    DRAW_LINE_METHOD);
        }
        synchronized (GESTURE_LOCK) {
            final List<GuideHandle> next = new ArrayList<>(handles);
            next.add(new GuideHandle(view, modelId, guideId, anchor));
            handles = List.copyOf(next);
        }
    }

    private static Point read(final Object point) throws ReflectiveOperationException {
        return new Point(coordinate(point, VECTOR_X_GETTER), coordinate(point, VECTOR_Y_GETTER));
    }

    /** Snaps a moved point to the nearest angled guide when it lies inside the native threshold. */
    public static boolean snapToAngledGuides(final Object actionPack, final Object point, final boolean selectionMode) {
        final ModelingGuideHostProfile currentProfile = profile;
        final RuntimeModelingGuideState currentState = state;
        if (!installed
                || currentProfile == null
                || currentState == null
                || selectionMode
                || actionPack == null
                || point == null) {
            return false;
        }
        try {
            final Object view = invoke(actionPack, currentProfile.actionViewMethod());
            if (view == null) {
                return false;
            }
            final Object completePack = invoke(view, COMPLETE_PACK_GETTER);
            if (!truthy(invoke(completePack, SNAP_TO_GUIDE_GETTER))
                    || !truthy(invoke(completePack, VISIBLE_GUIDE_GETTER))) {
                return false;
            }
            final String modelId = modelId(view);
            if (modelId == null) {
                return false;
            }
            final List<HostGuide> guides = readGuides(view);
            if (guides.isEmpty()) {
                return false;
            }
            final Object camera = invoke(view, CAMERA_GETTER);
            final float threshold =
                    SNAP_THRESHOLD_CAMERA_SCALE * ((Number) invoke(camera, CAMERA_SCALE_GETTER)).floatValue();
            final float[] canvas = canvasSize(view);
            if (canvas == null) {
                return false;
            }
            final float x = coordinate(point, VECTOR_X_GETTER);
            final float y = coordinate(point, VECTOR_Y_GETTER);
            HostGuide bestGuide = null;
            Point bestPoint = null;
            float bestDistance = Float.POSITIVE_INFINITY;
            boolean bestRotated = false;
            for (final HostGuide guide : guides) {
                final float baseAngle = ModelingGuideGeometry.defaultAngleDegrees(guide.orientation());
                final float angle = ModelingGuide.normalizeAngleDegrees(
                        currentState.angleOverride(modelId, guide.id()).orElse(baseAngle));
                final boolean rotated = !sameAngle(angle, baseAngle);
                final Line line =
                        ModelingGuideGeometry.line(guide.orientation(), guide.position(), angle, canvas[0], canvas[1]);
                final float distance = ModelingGuideGeometry.distance(line, x, y);
                if (distance < threshold && distance < bestDistance) {
                    bestDistance = distance;
                    bestGuide = guide;
                    bestPoint = ModelingGuideGeometry.project(line, x, y);
                    bestRotated = rotated;
                }
            }
            if (bestGuide == null || bestPoint == null || !bestRotated) {
                return false;
            }
            invoke(point, VECTOR_X_SETTER, bestPoint.x());
            invoke(point, VECTOR_Y_SETTER, bestPoint.y());
            final Object snapGuids = invoke(view, SNAP_GUIDES_GETTER);
            if (snapGuids instanceof Collection<?> collection) {
                @SuppressWarnings("unchecked")
                final Collection<Object> guidesSet = (Collection<Object>) collection;
                guidesSet.clear();
                guidesSet.add(bestGuide.guidObject());
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** Projects the native drag delta onto the guide direction closest to the requested movement. */
    public static Object constrainDelta(final Object delta, final Object actionPack) {
        final ModelingGuideHostProfile currentProfile = profile;
        final RuntimeModelingGuideState currentState = state;
        if (!installed
                || currentProfile == null
                || currentState == null
                || delta == null
                || !currentState.isConstraintEnabled()) {
            return delta;
        }
        try {
            if (actionPack != null) {
                final Object view = invoke(actionPack, currentProfile.actionViewMethod());
                if (view == null
                        || !view.getClass().getName().replace('.', '/').equals(currentProfile.modelingViewClass())) {
                    return delta;
                }
                if (view != currentView) {
                    currentView = view;
                    updateContext(view);
                }
            }
            final List<Point> directions = currentState.directions();
            if (directions.isEmpty()) {
                return delta;
            }
            final float dx = coordinate(delta, VECTOR_X_GETTER);
            final float dy = coordinate(delta, VECTOR_Y_GETTER);
            final Point constrained = ModelingGuideGeometry.constrainDelta(dx, dy, directions);
            if (constrained.x() != dx || constrained.y() != dy) {
                invoke(delta, VECTOR_X_SETTER, constrained.x());
                invoke(delta, VECTOR_Y_SETTER, constrained.y());
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Leave the native delta untouched on any host failure.
        }
        return delta;
    }

    /** Returns the current modeling guide snapshot after refreshing from the bound view. */
    public static List<ModelingGuide> currentGuides() {
        final RuntimeModelingGuideState currentState = state;
        if (!installed || currentState == null) {
            return List.of();
        }
        final Object view = currentView;
        if (view != null) {
            updateContext(view);
        }
        return currentState.snapshot();
    }

    /** Applies one guide angle to the active model and repaints the modeling canvas. */
    public static boolean setGuideAngle(final GuideId id, final float angleDegrees) {
        final RuntimeModelingGuideState currentState = state;
        if (!installed || currentState == null || id == null) {
            return false;
        }
        final Object view = currentView;
        if (view != null) {
            updateContext(view);
        }
        final boolean applied = currentState.setActiveAngle(id, angleDegrees);
        if (applied && view != null) {
            try {
                invoke(view, REPAINT_METHOD);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Repaint failure must not revoke the accepted angle.
            }
        }
        return applied;
    }

    /** Clears every guide angle override and repaints the modeling canvas. */
    public static void resetGuideAngles() {
        final RuntimeModelingGuideState currentState = state;
        if (!installed || currentState == null) {
            return;
        }
        final Object view = currentView;
        if (view != null) {
            updateContext(view);
        }
        currentState.clearAngleOverrides();
        if (view != null) {
            try {
                invoke(view, REPAINT_METHOD);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Repaint failure must not keep stale overrides.
            }
        }
    }

    /** Enables or disables the direction constraint on the shared state. */
    public static void setDirectionConstraintEnabled(final boolean enabled) {
        final RuntimeModelingGuideState currentState = state;
        if (currentState != null) {
            currentState.setConstraintEnabled(enabled);
        }
    }

    /** Returns whether the direction constraint is enabled. */
    public static boolean isDirectionConstraintEnabled() {
        final RuntimeModelingGuideState currentState = state;
        return currentState != null && currentState.isConstraintEnabled();
    }

    /** Subscribes to guide snapshot changes. */
    public static dev.turboism.sdk.plugin.Registration observe(
            final java.util.function.Consumer<List<ModelingGuide>> listener) {
        final RuntimeModelingGuideState currentState = state;
        if (currentState == null) {
            return () -> {};
        }
        return currentState.observe(listener);
    }

    private static String modelId(final Object view) throws ReflectiveOperationException {
        final Object model = invoke(view, MODEL_GETTER);
        final Object source = invoke(model, MODEL_SOURCE_GETTER);
        final Object guid = invoke(source, MODEL_SOURCE_GUID_GETTER);
        final Object value = invoke(guid, GUIDE_GUID_VALUE_METHOD);
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static void updateContext(final Object view) {
        final RuntimeModelingGuideState currentState = state;
        if (currentState == null || view == null) {
            return;
        }
        try {
            final String modelId = modelId(view);
            if (modelId == null) {
                return;
            }
            final List<HostGuide> hostGuides = readGuides(view);
            final List<GuideMetadata> metadata = new ArrayList<>(hostGuides.size());
            for (final HostGuide guide : hostGuides) {
                metadata.add(new GuideMetadata(guide.id(), guide.orientation(), guide.position()));
            }
            currentState.updateGuides(modelId, metadata);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Keep the previous state when the active view is not readable yet.
        }
    }

    private static List<HostGuide> readGuides(final Object view) throws ReflectiveOperationException {
        final Object model = invoke(view, MODEL_GETTER);
        final Object source = invoke(model, MODEL_SOURCE_GETTER);
        final Object setting = invoke(source, GUIDES_GETTER);
        final Object raw = invoke(setting, GUIDE_LIST_GETTER);
        if (!(raw instanceof Iterable<?> entries)) {
            return List.of();
        }
        final List<HostGuide> guides = new ArrayList<>();
        for (final Object guide : entries) {
            if (guide == null) {
                continue;
            }
            final Object guid = invoke(guide, GUIDE_GUID_GETTER);
            final Object idValue = invoke(guid, GUIDE_GUID_VALUE_METHOD);
            if (!(idValue instanceof String id) || id.isBlank()) {
                continue;
            }
            final GuideOrientation orientation = orientationOf(invoke(guide, GUIDE_TYPE_GETTER));
            final float position = floatValue(guide, GUIDE_POSITION_GETTER);
            guides.add(new HostGuide(guide, guid, id, orientation, position));
        }
        return List.copyOf(guides);
    }

    private static GuideOrientation orientationOf(final Object type) {
        if (type instanceof Enum<?> value) {
            try {
                return GuideOrientation.valueOf(value.name());
            } catch (IllegalArgumentException ignored) {
                // Fall through to the fail-closed error below.
            }
        }
        throw new IllegalStateException("unsupported native guide type");
    }

    private static float[] canvasSize(final Object view) throws ReflectiveOperationException {
        final Object model = invoke(view, MODEL_GETTER);
        final Object source = invoke(model, MODEL_SOURCE_GETTER);
        final Object canvas = invoke(source, CANVAS_GETTER);
        final int width = ((Number) invoke(canvas, CANVAS_WIDTH_GETTER)).intValue();
        final int height = ((Number) invoke(canvas, CANVAS_HEIGHT_GETTER)).intValue();
        if (width <= ORIGIN || height <= ORIGIN) {
            return null;
        }
        return new float[] {width, height};
    }

    private static Point[] viewportBounds(final Object view) throws ReflectiveOperationException {
        final Object completePack = invoke(view, COMPLETE_PACK_GETTER);
        final Object viewArea = invoke(view, VIEW_AREA_GETTER);
        final Object viewport = invoke(viewArea, VIEWPORT_GETTER);
        final Object panel = invoke(completePack, MAIN_PANEL_GETTER);
        final Object panelRect = invoke(panel, PANEL_RECT_GETTER);
        final Object camera = invoke(view, CAMERA_GETTER);
        final int viewX = ((Number) invoke(viewport, RECT_X_GETTER)).intValue();
        final int viewY = ((Number) invoke(viewport, RECT_Y_GETTER)).intValue();
        final int viewW = ((Number) invoke(viewport, RECT_WIDTH_GETTER)).intValue();
        final int viewH = ((Number) invoke(viewport, RECT_HEIGHT_GETTER)).intValue();
        final int panelH = ((Number) invoke(panelRect, PANEL_RECT_HEIGHT_GETTER)).intValue();
        final ClassLoader loader = view.getClass().getClassLoader();
        final Object topLeft = invoke(camera, TO_DOCUMENT_METHOD, newPoint(loader, viewX, -viewY));
        final Object bottomRight =
                invoke(camera, TO_DOCUMENT_METHOD, newPoint(loader, viewX + viewW, -viewY + viewH + panelH));
        return new Point[] {
            new Point(coordinate(topLeft, VECTOR_X_GETTER), coordinate(topLeft, VECTOR_Y_GETTER)),
            new Point(coordinate(bottomRight, VECTOR_X_GETTER), coordinate(bottomRight, VECTOR_Y_GETTER))
        };
    }

    private static float angleFor(final String modelId, final String guideId, final GuideOrientation orientation) {
        final RuntimeModelingGuideState currentState = state;
        final float base = ModelingGuideGeometry.defaultAngleDegrees(orientation);
        if (currentState == null || modelId == null) {
            return base;
        }
        return currentState.angleOverride(modelId, guideId).orElse(base);
    }

    private static boolean sameAngle(final float first, final float second) {
        return Math.abs(ModelingGuide.normalizeAngleDegrees(first) - ModelingGuide.normalizeAngleDegrees(second))
                <= 1.0e-4f;
    }

    private static boolean truthy(final Object value) {
        return value instanceof Boolean flag && flag;
    }

    private record HostGuide(
            Object guideObject, Object guidObject, String id, GuideOrientation orientation, float position) {}

    private record GuideHandle(Object view, String modelId, String guideId, Point anchor) {}

    private record GuideDrag(Object view, String modelId, String guideId, Point anchor) {}
}
