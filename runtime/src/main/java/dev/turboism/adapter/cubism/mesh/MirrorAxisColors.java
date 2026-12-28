package dev.turboism.adapter.cubism.mesh;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import java.awt.Color;
import java.lang.reflect.Constructor;

/**
 * Shared color palette for both mesh-edit and modeling-view mirror axes.
 *
 * <p>Matches Cubism's native mesh-edit mirror axis color {@code CColor(0, 255, 0)} so both
 * mirror workflows present a consistent visual language.</p>
 */
public final class MirrorAxisColors {
    /** Ccolor class. */
    public static final String CCOLOR_CLASS = "com.live2d.type.CColor";

    /** Axis red. */
    public static final int AXIS_RED = 0;
    /** Axis green. */
    public static final int AXIS_GREEN = 255;
    /** Axis blue. */
    public static final int AXIS_BLUE = 0;

    /** Muted axis red. */
    public static final int MUTED_AXIS_RED = 96;
    /** Muted axis green. */
    public static final int MUTED_AXIS_GREEN = 176;
    /** Muted axis blue. */
    public static final int MUTED_AXIS_BLUE = 96;

    /** Locked accent red. */
    public static final int LOCKED_ACCENT_RED = 229;
    /** Locked accent green. */
    public static final int LOCKED_ACCENT_GREEN = 142;
    /** Locked accent blue. */
    public static final int LOCKED_ACCENT_BLUE = 26;

    /** Outline dark red. */
    public static final int OUTLINE_DARK_RED = 24;
    /** Outline dark green. */
    public static final int OUTLINE_DARK_GREEN = 24;
    /** Outline dark blue. */
    public static final int OUTLINE_DARK_BLUE = 28;

    /** Muted outline dark red. */
    public static final int MUTED_OUTLINE_DARK_RED = 96;
    /** Muted outline dark green. */
    public static final int MUTED_OUTLINE_DARK_GREEN = 96;
    /** Muted outline dark blue. */
    public static final int MUTED_OUTLINE_DARK_BLUE = 104;

    /** Light rgb. */
    public static final int LIGHT_RGB = 255;

    /** Axis awt color. */
    public static final Color AXIS_AWT_COLOR = new Color(AXIS_RED, AXIS_GREEN, AXIS_BLUE);
    /** Muted axis awt color. */
    public static final Color MUTED_AXIS_AWT_COLOR = new Color(MUTED_AXIS_RED, MUTED_AXIS_GREEN, MUTED_AXIS_BLUE);
    /** Locked accent awt color. */
    public static final Color LOCKED_ACCENT_AWT_COLOR =
            new Color(LOCKED_ACCENT_RED, LOCKED_ACCENT_GREEN, LOCKED_ACCENT_BLUE);
    /** Outline dark awt color. */
    public static final Color OUTLINE_DARK_AWT_COLOR =
            new Color(OUTLINE_DARK_RED, OUTLINE_DARK_GREEN, OUTLINE_DARK_BLUE);
    /** Muted outline dark awt color. */
    public static final Color MUTED_OUTLINE_DARK_AWT_COLOR =
            new Color(MUTED_OUTLINE_DARK_RED, MUTED_OUTLINE_DARK_GREEN, MUTED_OUTLINE_DARK_BLUE);
    /** Light awt color. */
    public static final Color LIGHT_AWT_COLOR = new Color(LIGHT_RGB, LIGHT_RGB, LIGHT_RGB);

    private static final ReflectCaches.PerClassCache<Constructor<?>> HOST_COLOR_CTOR = ReflectCaches.perClass(type -> {
        try {
            return HostHandleBinder.publicConstructor(type, int.class, int.class, int.class);
        } catch (NoSuchMethodException failure) {
            return null;
        }
    });

    private MirrorAxisColors() {}

    /**
     * Builds a host {@code CColor} matching {@code template}'s class loader, or returns {@code fallback}.
     *
     * @param template the template
     * @param red the red
     * @param green the green
     * @param blue the blue
     * @return the created host color or fallback
     */
    public static Object createHostColorOrFallback(
            final Object template, final int red, final int green, final int blue) {
        if (template == null || !CCOLOR_CLASS.equals(template.getClass().getName())) {
            return template;
        }
        final Constructor<?> constructor = HOST_COLOR_CTOR.get(template.getClass());
        if (constructor == null) {
            return template;
        }
        try {
            return HostHandleBinder.newInstance(constructor, red, green, blue);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return template;
        }
    }
}
