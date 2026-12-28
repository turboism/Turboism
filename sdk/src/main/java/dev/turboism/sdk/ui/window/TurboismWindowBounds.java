package dev.turboism.sdk.ui.window;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Multi-monitor desktop work-area resolution and window-bounds clamping utilities for plugin-owned
 * and core Swing windows.
 *
 * <p>This type is an exception to the SDK UI contract: unlike the semantic host UI request types in
 * {@code dev.turboism.sdk.ui} (for example {@code DialogRequest} or {@code PanelView}) and unlike
 * {@code UiHostCapabilityService}, which must not expose Swing, AWT, Cubism host widgets, native
 * handles, or raw host objects, this utility is a <em>plugin-owned</em> convenience: a plugin
 * builds and positions its own plain JDK Swing/AWT window in the host JVM anyway, and these helpers
 * only compute virtual-desktop work areas and clamp plain JDK {@link Window} bounds. It is
 * <em>not</em> part of the {@code UiHostCapabilityService} host contract, it does not expose any
 * Cubism host type, and it does not render or manipulate host dialogs.</p>
 *
 * <p>All calculations use pure JDK AWT geometry and subtract per-monitor desktop insets
 * (taskbars, docks, and menu bars) via {@link Toolkit#getScreenInsets(GraphicsConfiguration)}.
 * Negative-origin and non-zero-origin secondary displays are supported throughout. Every AWT-querying
 * method degrades safely without throwing when {@link GraphicsEnvironment#isHeadless()} is
 * {@code true}.</p>
 */
public final class TurboismWindowBounds {

    private static final int HEADLESS_FALLBACK_WIDTH = 1920;
    private static final int HEADLESS_FALLBACK_HEIGHT = 1080;

    private TurboismWindowBounds() {}

    /**
     * Returns the usable work area of the screen described by {@code configuration}, excluding
     * operating-system taskbar and dock insets.
     *
     * <p>When {@code configuration} is {@code null}, this method falls back to
     * {@link #defaultWorkArea()}. When running headless, insets are treated as zero so no
     * {@link java.awt.HeadlessException} is thrown.</p>
     *
     * @param configuration target display configuration, or {@code null} for the default screen
     * @return usable work area rectangle for the target display
     */
    public static Rectangle workArea(final GraphicsConfiguration configuration) {
        if (configuration == null) {
            return defaultWorkArea();
        }
        final Rectangle screenBounds = configuration.getBounds();
        if (screenBounds == null || screenBounds.width <= 0 || screenBounds.height <= 0) {
            return defaultWorkArea();
        }
        if (GraphicsEnvironment.isHeadless()) {
            return new Rectangle(screenBounds);
        }
        final Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        return workArea(screenBounds, insets);
    }

    /**
     * Returns the screen rectangle remaining after subtracting operating-system desktop insets.
     *
     * <p>Supports displays with negative ({@code x < 0} or {@code y < 0}) or non-zero origins. If
     * the subtracted width or height is non-positive, a copy of {@code screenBounds} is returned.</p>
     *
     * @param screenBounds full display bounds in virtual desktop coordinates
     * @param insets taskbar/dock insets for that display, or {@code null} for zero insets
     * @return usable work area rectangle for the display
     */
    public static Rectangle workArea(final Rectangle screenBounds, final Insets insets) {
        Objects.requireNonNull(screenBounds, "screenBounds");
        final int left = insets != null ? insets.left : 0;
        final int top = insets != null ? insets.top : 0;
        final int right = insets != null ? insets.right : 0;
        final int bottom = insets != null ? insets.bottom : 0;
        final int width = screenBounds.width - left - right;
        final int height = screenBounds.height - top - bottom;
        if (width <= 0 || height <= 0) {
            return new Rectangle(screenBounds);
        }
        return new Rectangle(screenBounds.x + left, screenBounds.y + top, width, height);
    }

    /**
     * Returns the usable work area of the default display, falling back to full screen size or a
     * safe default rectangle in headless mode.
     *
     * @return usable work area rectangle of the default display
     */
    public static Rectangle defaultWorkArea() {
        if (GraphicsEnvironment.isHeadless()) {
            return new Rectangle(0, 0, HEADLESS_FALLBACK_WIDTH, HEADLESS_FALLBACK_HEIGHT);
        }
        final Rectangle usable =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (usable != null && usable.width > 0 && usable.height > 0) {
            return new Rectangle(usable);
        }
        final Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        return new Rectangle(0, 0, screenSize.width, screenSize.height);
    }

    /**
     * Selects the target screen work area for {@code windowBounds} from a list of connected screen
     * work areas.
     *
     * <p>When {@code windowBounds} has positive dimensions and intersects one or more connected
     * screen work areas, the work area with the largest intersection area is returned. Otherwise,
     * {@code fallbackWorkArea} is returned when valid, falling back to the first valid entry in
     * {@code screenWorkAreas}, or {@code null} when no valid work area is available.</p>
     *
     * @param windowBounds current window bounds in virtual desktop coordinates, or {@code null}
     * @param screenWorkAreas connected display work areas, or {@code null}
     * @param fallbackWorkArea fallback work area (for example, the owner's display), or {@code null}
     * @return copy of the selected work area, or {@code null} if no valid work area was provided
     */
    public static Rectangle selectWorkArea(
            final Rectangle windowBounds, final List<Rectangle> screenWorkAreas, final Rectangle fallbackWorkArea) {
        if (hasPositiveSize(windowBounds) && screenWorkAreas != null) {
            Rectangle best = null;
            long bestArea = 0L;
            for (final Rectangle candidate : screenWorkAreas) {
                if (!hasPositiveSize(candidate)) {
                    continue;
                }
                final Rectangle overlap = candidate.intersection(windowBounds);
                if (overlap.width > 0 && overlap.height > 0) {
                    final long area = (long) overlap.width * (long) overlap.height;
                    if (area > bestArea) {
                        bestArea = area;
                        best = candidate;
                    }
                }
            }
            if (best != null) {
                return new Rectangle(best);
            }
        }
        if (hasPositiveSize(fallbackWorkArea)) {
            return new Rectangle(fallbackWorkArea);
        }
        if (screenWorkAreas != null) {
            for (final Rectangle candidate : screenWorkAreas) {
                if (hasPositiveSize(candidate)) {
                    return new Rectangle(candidate);
                }
            }
        }
        return null;
    }

    /**
     * Clamps {@code bounds} so that its size fits within {@code workArea} and its entire rectangle
     * lies inside {@code workArea}.
     *
     * <p>Works with negative-origin and non-zero-origin work areas. If {@code workArea} has
     * non-positive dimensions, a copy of {@code bounds} is returned unchanged.</p>
     *
     * @param bounds window bounds to clamp
     * @param workArea target display work area
     * @return clamped bounds rectangle inside {@code workArea}
     */
    public static Rectangle clamp(final Rectangle bounds, final Rectangle workArea) {
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(workArea, "workArea");
        if (!hasPositiveSize(workArea)) {
            return new Rectangle(bounds);
        }
        final int width = Math.min(Math.max(0, bounds.width), workArea.width);
        final int height = Math.min(Math.max(0, bounds.height), workArea.height);
        final int maxX = workArea.x + workArea.width - width;
        final int maxY = workArea.y + workArea.height - height;
        final int x = Math.min(Math.max(bounds.x, workArea.x), maxX);
        final int y = Math.min(Math.max(bounds.y, workArea.y), maxY);
        return new Rectangle(x, y, width, height);
    }

    /**
     * Fits the requested {@code width} and {@code height} into {@code workArea} and centers the
     * resulting rectangle within {@code workArea}.
     *
     * @param width requested window width
     * @param height requested window height
     * @param workArea target display work area
     * @return centered rectangle fitted inside {@code workArea}
     */
    public static Rectangle center(final int width, final int height, final Rectangle workArea) {
        Objects.requireNonNull(workArea, "workArea");
        final int clampedWidth = Math.max(0, width);
        final int clampedHeight = Math.max(0, height);
        if (!hasPositiveSize(workArea)) {
            return new Rectangle(workArea.x, workArea.y, clampedWidth, clampedHeight);
        }
        final int fittedWidth = Math.min(clampedWidth, workArea.width);
        final int fittedHeight = Math.min(clampedHeight, workArea.height);
        final int x = workArea.x + Math.max(0, (workArea.width - fittedWidth) / 2);
        final int y = workArea.y + Math.max(0, (workArea.height - fittedHeight) / 2);
        return new Rectangle(x, y, fittedWidth, fittedHeight);
    }

    /**
     * Resolves the usable desktop work area for {@code reference}.
     *
     * <p>For a positioned or visible window, this prefers the connected display whose work area has
     * the largest intersection with the window's bounds. When no connected display intersects the
     * window (for example, before initial placement or after a secondary display is disconnected),
     * it falls back to the window's owner configuration, then the component's own configuration,
     * and finally {@link #defaultWorkArea()}.</p>
     *
     * @param reference target window or reference component, or {@code null}
     * @return resolved usable desktop work area
     */
    public static Rectangle usableBounds(final Component reference) {
        return usableBounds(reference, null);
    }

    /**
     * Resolves the usable desktop work area for {@code target}, using {@code fallbackReference}
     * when {@code target} has no valid display intersection or owner configuration.
     *
     * @param target target window or component, or {@code null}
     * @param fallbackReference optional fallback component (for example, the host editor frame),
     *     or {@code null}
     * @return resolved usable desktop work area
     */
    public static Rectangle usableBounds(final Component target, final Component fallbackReference) {
        if (GraphicsEnvironment.isHeadless()) {
            return defaultWorkArea();
        }
        final Rectangle fallback = resolveFallbackWorkArea(target, fallbackReference);
        final Rectangle targetBounds = positionedScreenBounds(target);
        if (hasPositiveSize(targetBounds)) {
            final Rectangle selected = selectWorkArea(targetBounds, connectedWorkAreas(), fallback);
            if (selected != null) {
                return selected;
            }
        }
        return fallback != null ? fallback : defaultWorkArea();
    }

    /**
     * Clamps {@code window} into the usable work area of its active display (or its owner's
     * display if disconnected), updating bounds only when a change is needed.
     *
     * @param window window to clamp, or {@code null} (no-op)
     */
    public static void fitIntoUsableArea(final Window window) {
        fitIntoUsableArea(window, null);
    }

    /**
     * Clamps {@code window} into the usable work area of its active display, falling back to
     * {@code fallbackReference}'s display when {@code window} has no owner and no active display
     * intersection.
     *
     * @param window window to clamp, or {@code null} (no-op)
     * @param fallbackReference optional fallback component (for example, the host editor frame),
     *     or {@code null}
     */
    public static void fitIntoUsableArea(final Window window, final Component fallbackReference) {
        if (window == null || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Rectangle usable = usableBounds(window, fallbackReference);
        final Rectangle bounds = window.getBounds();
        final Rectangle clamped = clamp(bounds, usable);
        if (!bounds.equals(clamped)) {
            window.setBounds(clamped);
        }
    }

    private static List<Rectangle> connectedWorkAreas() {
        final GraphicsDevice[] devices =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        final List<Rectangle> areas = new ArrayList<>(devices.length);
        for (final GraphicsDevice device : devices) {
            if (device == null) {
                continue;
            }
            final GraphicsConfiguration config = device.getDefaultConfiguration();
            if (config != null) {
                areas.add(workArea(config));
            }
        }
        return areas;
    }

    private static Rectangle positionedScreenBounds(final Component component) {
        if (component == null) {
            return null;
        }
        if (component instanceof Window window) {
            final Rectangle bounds = window.getBounds();
            if (!hasPositiveSize(bounds)) {
                return null;
            }
            // A newly constructed unshown window with an owner defaults to (0, 0, w, h); treat it
            // as unpositioned so owner/fallback display resolution wins until it is placed.
            if (!window.isVisible() && bounds.x == 0 && bounds.y == 0 && window.getOwner() != null) {
                return null;
            }
            return bounds;
        }
        if (component.isShowing() && component.getWidth() > 0 && component.getHeight() > 0) {
            final Point onScreen = component.getLocationOnScreen();
            return new Rectangle(onScreen.x, onScreen.y, component.getWidth(), component.getHeight());
        }
        return null;
    }

    private static Rectangle resolveFallbackWorkArea(final Component target, final Component fallbackReference) {
        if (target instanceof Window window) {
            final Window owner = window.getOwner();
            final Rectangle ownerArea = workAreaIfAvailable(owner);
            if (ownerArea != null) {
                return ownerArea;
            }
        }
        final Rectangle fallbackArea = workAreaIfAvailable(fallbackReference);
        if (fallbackArea != null) {
            return fallbackArea;
        }
        return workAreaIfAvailable(target);
    }

    private static Rectangle workAreaIfAvailable(final Component component) {
        if (component == null) {
            return null;
        }
        final GraphicsConfiguration config = component.getGraphicsConfiguration();
        return config != null ? workArea(config) : null;
    }

    private static boolean hasPositiveSize(final Rectangle rectangle) {
        return rectangle != null && rectangle.width > 0 && rectangle.height > 0;
    }
}
