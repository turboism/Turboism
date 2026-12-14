package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.*;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry.Line;
import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry.Point;
import java.awt.event.MouseEvent;

/** Keeps the rendered handles and their input targets in the same camera space. */
final class NativeMeshMirrorAxisGesture {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String CAMERA = "getCameraManager";

    private static final String SCENE_GRAPH = "getSceneGraph";
    private static final String EDIT_MODE = "getCurrentEditMode";
    private static final String SAFE_PLANE = "isSafeEditOnPlaneXY";
    private static final String TO_COMPONENT = "documentToComponent";
    private static final String TO_DOCUMENT = "componentToDocument";
    private static final String MOUSE_EVENT = hostSymbol("mouseEvent");
    private static final String COMPONENT_POINT = hostSymbol("componentPoint");
    private static final String X = "getX";
    private static final String Y = "getY";
    private static final String AXIS_POSITION_INPUT = "getAxisSlidable";
    private static final String SET_VALUE = "setValue";
    private static final String GET_VALUE = "getValue";
    private static final String MIRROR_METHOD = hostSymbol("mirrorMethod");
    private static final String MIRROR_POSITION = hostSymbol("mirrorPosition");
    private static final Class<?>[] FLOAT_PARAMETER = {float.class};
    private static final String REPAINT = "repaintCanvas";
    private static final float ROTATION_ARM = 64.0f;
    private static final float LOCK_BUTTON_OFFSET = 64.0f;
    private static final float MOVE_RADIUS = 9.0f;
    private static final float ROTATE_RADIUS = 8.0f;
    private static final float LOCK_RADIUS = 11.0f;
    private static final int LOCK_RING_SEGMENTS = 12;
    private static final float LOCK_BODY_HALF_WIDTH = 4.5f;
    private static final float LOCK_BODY_TOP_OFFSET = -0.5f;
    private static final float LOCK_BODY_BOTTOM_OFFSET = 6.0f;
    private static final float LOCK_SHACKLE_HALF_WIDTH = 3.0f;
    private static final float LOCK_SHACKLE_ARCH_HALF_WIDTH = 2.0f;
    private static final float LOCK_SHACKLE_SHOULDER_OFFSET = -3.5f;
    private static final float LOCK_SHACKLE_CROWN_OFFSET = -5.5f;
    private static final float LOCK_SHACKLE_OPEN_RIGHT_OFFSET = -2.2f;
    private static final double FULL_CIRCLE_RADIANS = Math.PI * 2.0;
    private static final float HIT_PADDING = 4.0f;
    private static final float PROJECTION_PROBE = 1024.0f;
    private static final float MARKER_WIDTH = 2.0f;
    private static final float MARKER_DEPTH = 0.0f;
    private static final String LOCKED_BADGE_ENTITY = "MeshEditMirrorLockButton";
    private static final String UNLOCKED_BADGE_ENTITY = "MeshEditMirrorUnlockButton";
    private static final String CENTER_ENTITY = "MeshEditMirrorCenterHandle";
    private static final String LOCKED_CENTER_ENTITY = "MeshEditMirrorCenterHandleLocked";
    private static final int CENTER_ORDER = 94;

    private final MirrorAxisLockBadge centerHandle = new MirrorAxisLockBadge(
            LOCKED_CENTER_ENTITY, CENTER_ENTITY, MirrorAxisIcons::centerHandleIcon, CENTER_ORDER);
    private final MirrorAxisLockBadge lockBadge = new MirrorAxisLockBadge(LOCKED_BADGE_ENTITY, UNLOCKED_BADGE_ENTITY);
    private volatile Guide guide;
    private volatile Drag drag;
    private volatile Object consumedView;

    private void clearWidgets() {
        centerHandle.clear();
        lockBadge.clear();
    }

    void clear() {
        clearWidgets();
        guide = null;
        drag = null;
        consumedView = null;
    }

    void draw(
            final RuntimeMeshMirrorAxisService axis,
            final Line line,
            final Object view,
            final Object drawer,
            final Object color) {
        if (view == null || line == null) {
            clearWidgets();
            guide = null;
            return;
        }
        try {
            final Object camera = invoke(view, CAMERA);
            if (!Boolean.TRUE.equals(invoke(camera, SAFE_PLANE))) {
                clearWidgets();
                guide = null;
                return;
            }
            final Point center = axis.handleCenter(line);
            final Handles handles = projectHandles(view, camera, center, line.direction());
            final Point move = handles.move();
            final Point rotate = handles.rotate();
            final boolean locked = axis.isLocked();
            final Object handleColor = locked
                    ? MirrorAxisColors.createHostColorOrFallback(
                            color,
                            MirrorAxisColors.MUTED_AXIS_RED,
                            MirrorAxisColors.MUTED_AXIS_GREEN,
                            MirrorAxisColors.MUTED_AXIS_BLUE)
                    : color;
            final Object graph = invoke(view, SCENE_GRAPH);
            if (!centerHandle.draw(graph, move.x(), move.y(), locked)) {
                drawMarker(view, camera, drawer, handleColor, new Point[] {
                    new Point(move.x() - MOVE_RADIUS, move.y()),
                    new Point(move.x(), move.y() - MOVE_RADIUS),
                    new Point(move.x() + MOVE_RADIUS, move.y()),
                    new Point(move.x(), move.y() + MOVE_RADIUS)
                });
            }
            drawMarker(view, camera, drawer, handleColor, new Point[] {
                new Point(rotate.x() - ROTATE_RADIUS, rotate.y() - ROTATE_RADIUS),
                new Point(rotate.x() + ROTATE_RADIUS, rotate.y() - ROTATE_RADIUS),
                new Point(rotate.x() + ROTATE_RADIUS, rotate.y() + ROTATE_RADIUS),
                new Point(rotate.x() - ROTATE_RADIUS, rotate.y() + ROTATE_RADIUS)
            });
            final Point lock = handles.lock();
            if (!lockBadge.draw(graph, lock.x(), lock.y(), locked)) {
                final Object lockColor = locked
                        ? MirrorAxisColors.createHostColorOrFallback(
                                color,
                                MirrorAxisColors.LOCKED_ACCENT_RED,
                                MirrorAxisColors.LOCKED_ACCENT_GREEN,
                                MirrorAxisColors.LOCKED_ACCENT_BLUE)
                        : color;
                drawFallbackLockButton(view, camera, drawer, lockColor, lock, locked);
            }
            guide = new Guide(view, invoke(view, EDIT_MODE), center, line.direction());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            clearWidgets();
            guide = null;
        }
    }

    boolean input(
            final Object view,
            final Object event,
            final Object panel,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui) {
        final Guide visible = guide;
        final Drag captured = drag;
        final Object consumed = consumedView;
        if (event == null || (visible == null && captured == null && consumed == null)) return false;
        try {
            if (!(invoke(event, MOUSE_EVENT) instanceof MouseEvent mouse)) return false;
            final int id = mouse.getID();
            final boolean sameGesture = captured != null && captured.guide().view() == view;
            final boolean sameConsumed = consumed != null && consumed == view;
            if (id == MouseEvent.MOUSE_RELEASED
                    && mouse.getButton() == MouseEvent.BUTTON1
                    && (sameGesture || sameConsumed)) {
                drag = null;
                consumedView = null;
                return true;
            }
            if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_DRAGGED) return false;
            final boolean pressed = id == MouseEvent.MOUSE_PRESSED;
            if (pressed) {
                drag = null;
                consumedView = null;
            } else if (sameConsumed) {
                return true;
            } else if (!sameGesture) {
                return false;
            }
            final boolean consume = !pressed && sameGesture;
            if (visible == null
                    || visible.view() != view
                    || visible.editMode() == null
                    || ui.contribution() == null
                    || panel == null) return consume;
            if (pressed
                    && (mouse.getButton() != MouseEvent.BUTTON1
                            || mouse.isAltDown()
                            || mouse.isControlDown()
                            || mouse.isShiftDown()
                            || mouse.isMetaDown())) return false;
            if (invoke(view, EDIT_MODE) != visible.editMode()) return consume;
            final Object mirror = NativeMeshMirrorCounterpartOps.hostMirror(view);
            if (mirror == null || !Boolean.TRUE.equals(invoke(mirror, MIRROR_METHOD, visible.editMode())))
                return consume;
            final Object camera = invoke(view, CAMERA);
            if (!Boolean.TRUE.equals(invoke(camera, SAFE_PLANE))) return consume;
            final Object componentPoint = invoke(event, COMPONENT_POINT);
            final Point document = read(invoke(camera, TO_DOCUMENT, componentPoint));
            if (pressed) {
                final Handles handles = projectHandles(view, camera, visible.center(), visible.direction());
                final Point screen = read(componentPoint);
                if (hits(screen, handles.lock(), LOCK_RADIUS)) {
                    axis.setLocked(!axis.isLocked());
                    consumedView = view;
                    invoke(view, REPAINT);
                    return true;
                }
                if (axis.isLocked()) return false;
                final boolean rotate = hits(screen, handles.rotate(), ROTATE_RADIUS);
                if (!rotate && !hits(screen, handles.move(), MOVE_RADIUS)) return false;
                drag = new Drag(visible, document, axis.currentAngleDegrees(), rotate);
                return true;
            }
            if (captured.guide().editMode() == visible.editMode()) {
                update(captured, document, panel, mirror, axis, ui);
                invoke(view, REPAINT);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return (captured != null && captured.guide().view() == view) || (consumed != null && consumed == view);
        }
    }

    private static void update(
            final Drag drag,
            final Point target,
            final Object panel,
            final Object mirror,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui)
            throws ReflectiveOperationException {
        final Point start = drag.start();
        final Point pivot = drag.guide().center();
        final Point center = drag.rotate()
                ? pivot
                : new Point(pivot.x() + (target.x() - start.x()), pivot.y() + (target.y() - start.y()));
        final float angle = drag.rotate() ? angleAt(drag.angle(), pivot, start, target) : drag.angle();
        final RuntimeMeshMirrorAxisService.Placement placement = axis.placement(center, angle);
        if (placement == null || !Float.isFinite(placement.position())) return;
        axis.applyPlacement(placement, syncPositionInput(panel, mirror, placement.position()), angle);
        if (drag.rotate()) ui.syncAngleInput(panel, axis.currentAngleDegrees());
    }

    static float syncPositionInput(final Object panel, final Object mirror, final float position)
            throws ReflectiveOperationException {
        final float previous = number(invoke(mirror, MIRROR_POSITION)).floatValue();
        if (position == previous) return previous;
        final Object positionInput = invoke(panel, AXIS_POSITION_INPUT);
        invoke(positionInput, SET_VALUE, position);
        final float actual = number(invoke(positionInput, GET_VALUE)).floatValue();
        if (actual != number(invoke(mirror, MIRROR_POSITION)).floatValue()) {
            call(mirror, MIRROR_METHOD, FLOAT_PARAMETER, actual);
        }
        return actual;
    }

    static float angleAt(final float initial, final Point pivot, final Point start, final Point target) {
        final double startX = start.x() - pivot.x();
        final double startY = start.y() - pivot.y();
        final double targetX = target.x() - pivot.x();
        final double targetY = target.y() - pivot.y();
        return initial
                + (float) Math.toDegrees(
                        Math.atan2(startX * targetY - startY * targetX, startX * targetX + startY * targetY));
    }

    private static Handles projectHandles(
            final Object view, final Object camera, final Point center, final Point direction)
            throws ReflectiveOperationException {
        final Point move = read(invoke(camera, TO_COMPONENT, vector(view, center)));
        final Point probe =
                new Point(center.x() + direction.x() * PROJECTION_PROBE, center.y() + direction.y() * PROJECTION_PROBE);
        final Point end = read(invoke(camera, TO_COMPONENT, vector(view, probe)));
        final float dx = end.x() - move.x();
        final float dy = end.y() - move.y();
        final double length = Math.hypot(dx, dy);
        if (!(length > 0.0)) throw new IllegalStateException("Mirror handle projection has no length");
        final float rotateScale = (float) (ROTATION_ARM / length);
        final float lockScale = (float) (LOCK_BUTTON_OFFSET / length);
        return new Handles(
                move,
                new Point(move.x() + dx * rotateScale, move.y() + dy * rotateScale),
                new Point(move.x() - dx * lockScale, move.y() - dy * lockScale));
    }

    private static void drawFallbackLockButton(
            final Object view,
            final Object camera,
            final Object drawer,
            final Object color,
            final Point center,
            final boolean locked)
            throws ReflectiveOperationException {
        final Point[] ring = new Point[LOCK_RING_SEGMENTS];
        for (int index = 0; index < LOCK_RING_SEGMENTS; index++) {
            final double theta = FULL_CIRCLE_RADIANS * index / LOCK_RING_SEGMENTS;
            ring[index] = new Point(
                    center.x() + (float) (Math.cos(theta) * LOCK_RADIUS),
                    center.y() + (float) (Math.sin(theta) * LOCK_RADIUS));
        }
        drawMarker(view, camera, drawer, color, ring);
        drawMarker(view, camera, drawer, color, new Point[] {
            new Point(center.x() - LOCK_BODY_HALF_WIDTH, center.y() + LOCK_BODY_TOP_OFFSET),
            new Point(center.x() + LOCK_BODY_HALF_WIDTH, center.y() + LOCK_BODY_TOP_OFFSET),
            new Point(center.x() + LOCK_BODY_HALF_WIDTH, center.y() + LOCK_BODY_BOTTOM_OFFSET),
            new Point(center.x() - LOCK_BODY_HALF_WIDTH, center.y() + LOCK_BODY_BOTTOM_OFFSET)
        });
        final float rightShackleEndY = center.y() + (locked ? LOCK_BODY_TOP_OFFSET : LOCK_SHACKLE_OPEN_RIGHT_OFFSET);
        drawPolyline(view, camera, drawer, color, new Point[] {
            new Point(center.x() - LOCK_SHACKLE_HALF_WIDTH, center.y() + LOCK_BODY_TOP_OFFSET),
            new Point(center.x() - LOCK_SHACKLE_HALF_WIDTH, center.y() + LOCK_SHACKLE_SHOULDER_OFFSET),
            new Point(center.x() - LOCK_SHACKLE_ARCH_HALF_WIDTH, center.y() + LOCK_SHACKLE_CROWN_OFFSET),
            new Point(center.x() + LOCK_SHACKLE_ARCH_HALF_WIDTH, center.y() + LOCK_SHACKLE_CROWN_OFFSET),
            new Point(center.x() + LOCK_SHACKLE_HALF_WIDTH, center.y() + LOCK_SHACKLE_SHOULDER_OFFSET),
            new Point(center.x() + LOCK_SHACKLE_HALF_WIDTH, rightShackleEndY)
        });
    }

    private static void drawMarker(
            final Object view, final Object camera, final Object drawer, final Object color, final Point[] vertices)
            throws ReflectiveOperationException {
        drawSegments(view, camera, drawer, color, vertices, true);
    }

    private static void drawPolyline(
            final Object view, final Object camera, final Object drawer, final Object color, final Point[] vertices)
            throws ReflectiveOperationException {
        drawSegments(view, camera, drawer, color, vertices, false);
    }

    private static void drawSegments(
            final Object view,
            final Object camera,
            final Object drawer,
            final Object color,
            final Point[] vertices,
            final boolean closed)
            throws ReflectiveOperationException {
        final Object[] points = new Object[vertices.length];
        for (int index = 0; index < vertices.length; index++) {
            final Point vertex = vertices[index];
            points[index] = invoke(
                    camera,
                    TO_DOCUMENT,
                    point(view.getClass().getClassLoader(), Math.round(vertex.x()), Math.round(vertex.y())));
        }
        final int segmentCount = closed ? points.length : points.length - 1;
        for (int index = 0; index < segmentCount; index++) {
            invoke(
                    drawer,
                    MIRROR_METHOD,
                    points[index],
                    points[(index + 1) % points.length],
                    color,
                    MARKER_WIDTH,
                    MARKER_DEPTH);
        }
    }

    private static boolean hits(final Point mouse, final Point handle, final float radius) {
        return Math.hypot(mouse.x() - handle.x(), mouse.y() - handle.y()) <= radius + HIT_PADDING;
    }

    private static Point read(final Object point) throws ReflectiveOperationException {
        return new Point(coordinate(point, X), coordinate(point, Y));
    }

    private record Guide(Object view, Object editMode, Point center, Point direction) {}

    private record Handles(Point move, Point rotate, Point lock) {}

    private record Drag(Guide guide, Point start, float angle, boolean rotate) {}
}
