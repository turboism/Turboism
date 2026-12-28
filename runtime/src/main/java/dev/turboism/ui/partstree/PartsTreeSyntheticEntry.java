package dev.turboism.ui.partstree;

import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.awt.image.BufferedImage;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/**
 * Payload stored as the {@code userObject} of a synthetic Parts tree row node.
 *
 * <p>Holding this Turboism-owned record on UI tree nodes avoids touching native model sources and
 * lets renderer and interaction bridges recognize synthetic rows in constant time.</p>
 */
public final class PartsTreeSyntheticEntry {

    private static final String BADGE_OPEN = " [";
    private static final String BADGE_CLOSE = "]";

    private final String pluginId;
    private final PartsTreeCustomObject object;
    private final PartsTreeCustomObjectType type;
    private final Icon icon;

    /**
     * Creates a synthetic row payload and pre-builds its Swing icon when provided.
     *
     * @param pluginId owning plugin identifier
     * @param object immutable custom object snapshot
     * @param type registered custom object type definition
     */
    public PartsTreeSyntheticEntry(
            final String pluginId, final PartsTreeCustomObject object, final PartsTreeCustomObjectType type) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.object = Objects.requireNonNull(object, "object");
        this.type = Objects.requireNonNull(type, "type");
        this.icon = buildIcon(object.iconOverride().or(type::defaultIcon).orElse(null));
    }

    /**
     * Returns the owning plugin identifier.
     *
     * @return the plugin id
     */
    public String pluginId() {
        return pluginId;
    }

    /**
     * Returns the custom object snapshot.
     *
     * @return the object
     */
    public PartsTreeCustomObject object() {
        return object;
    }

    /**
     * Returns the registered custom object type.
     *
     * @return the type
     */
    public PartsTreeCustomObjectType type() {
        return type;
    }

    /**
     * Returns the pre-built Swing icon for this row, or {@code null} if none is supplied.
     *
     * @return the icon
     */
    public Icon icon() {
        return icon;
    }

    /**
     * Returns the formatted row text including any non-empty status badge.
     *
     * @return the formatted label
     */
    public String formattedLabel() {
        final String badge = object.statusBadge();
        if (badge.isEmpty()) {
            return object.displayName();
        }
        return object.displayName() + BADGE_OPEN + badge + BADGE_CLOSE;
    }

    @Override
    public String toString() {
        return formattedLabel();
    }

    private static Icon buildIcon(final UiRasterImage image) {
        if (image == null) {
            return null;
        }
        final int width = image.width();
        final int height = image.height();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final int[] argb = image.argb();
        final BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, argb, 0, width);
        return new ImageIcon(buffered);
    }
}
