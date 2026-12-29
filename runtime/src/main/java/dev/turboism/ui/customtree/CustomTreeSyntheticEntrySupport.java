package dev.turboism.ui.customtree;

import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.Optional;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/**
 * Shared base payload and Swing helper utilities for synthetic custom tree row nodes.
 *
 * @param <T> custom object type definition
 * @param <O> custom object snapshot
 */
public abstract class CustomTreeSyntheticEntrySupport<T, O> {

    private static final String BADGE_OPEN = " [";
    private static final String BADGE_CLOSE = "]";
    private static final Color ACTIVE_TINT = new Color(0x63, 0xB3, 0xED);
    private static final Color PAUSED_TINT = new Color(0xA0, 0xAE, 0xC0);
    private static final Color WARNING_TINT = new Color(0xF6, 0xAD, 0x55);
    private static final Color ERROR_TINT = new Color(0xFC, 0x81, 0x81);

    private final String pluginId;
    private final O object;
    private final T type;
    private final String displayName;
    private final String statusBadge;
    private final Icon icon;

    /**
     * Creates a synthetic row payload and pre-builds its Swing icon when provided.
     *
     * @param pluginId owning plugin identifier
     * @param object immutable custom object snapshot
     * @param type registered custom object type definition
     * @param displayName primary row display name
     * @param statusBadge optional status badge suffix
     * @param iconOverride optional row-specific icon override
     * @param defaultIcon optional type default icon
     */
    protected CustomTreeSyntheticEntrySupport(
            final String pluginId,
            final O object,
            final T type,
            final String displayName,
            final String statusBadge,
            final Optional<UiRasterImage> iconOverride,
            final Optional<UiRasterImage> defaultIcon) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.object = Objects.requireNonNull(object, "object");
        this.type = Objects.requireNonNull(type, "type");
        this.displayName = displayName;
        this.statusBadge = statusBadge;
        this.icon = buildIcon(iconOverride, defaultIcon);
    }

    /** Visual status tone category shared across custom tree surfaces. */
    public enum StatusTone {
        /** Active custom object tone. */
        ACTIVE,
        /** Paused custom object tone. */
        PAUSED,
        /** Warning custom object tone. */
        WARNING,
        /** Error custom object tone. */
        ERROR
    }

    /**
     * Returns the owning plugin identifier.
     *
     * @return owning plugin identifier
     */
    public final String pluginId() {
        return pluginId;
    }

    /**
     * Returns the custom object snapshot.
     *
     * @return custom object snapshot
     */
    public final O object() {
        return object;
    }

    /**
     * Returns the registered custom object type.
     *
     * @return registered custom object type
     */
    public final T type() {
        return type;
    }

    /**
     * Returns the pre-built Swing icon, or {@code null}.
     *
     * @return pre-built Swing icon, or {@code null}
     */
    public final Icon icon() {
        return icon;
    }

    /**
     * Returns the formatted row text including any non-empty status badge.
     *
     * @return formatted row text
     */
    public final String formattedLabel() {
        return formattedLabel(displayName, statusBadge);
    }

    @Override
    public final String toString() {
        return formattedLabel();
    }

    /**
     * Resolves the foreground tint color for {@code tone}.
     *
     * @param tone visual status tone
     * @return foreground color, or {@code null}
     */
    public static Color tintFor(final StatusTone tone) {
        if (tone == null) {
            return null;
        }
        return switch (tone) {
            case ACTIVE -> ACTIVE_TINT;
            case PAUSED -> PAUSED_TINT;
            case WARNING -> WARNING_TINT;
            case ERROR -> ERROR_TINT;
        };
    }

    /**
     * Formats a synthetic row label with an optional compact status badge suffix.
     *
     * @param displayName primary name
     * @param statusBadge optional badge
     * @return formatted label
     */
    public static String formattedLabel(final String displayName, final String statusBadge) {
        if (statusBadge == null || statusBadge.isEmpty()) {
            return displayName;
        }
        return displayName + BADGE_OPEN + statusBadge + BADGE_CLOSE;
    }

    /**
     * Builds a Swing icon from an optional row override falling back to a type default icon.
     *
     * @param iconOverride optional row icon
     * @param defaultIcon optional default icon
     * @return Swing icon or {@code null}
     */
    public static Icon buildIcon(
            final Optional<UiRasterImage> iconOverride, final Optional<UiRasterImage> defaultIcon) {
        return buildIcon(iconOverride.or(() -> defaultIcon).orElse(null));
    }

    /**
     * Converts a {@link UiRasterImage} into a Swing {@link ImageIcon}.
     *
     * @param image source raster image, or {@code null}
     * @return Swing icon or {@code null}
     */
    public static Icon buildIcon(final UiRasterImage image) {
        if (image == null || image.width() <= 0 || image.height() <= 0) {
            return null;
        }
        final int width = image.width();
        final int height = image.height();
        final BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, image.argb(), 0, width);
        return new ImageIcon(buffered);
    }
}
