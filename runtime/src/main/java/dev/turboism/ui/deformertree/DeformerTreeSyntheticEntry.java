package dev.turboism.ui.deformertree;

import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.awt.image.BufferedImage;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/**
 * Payload stored as the {@code userObject} of a synthetic Deformer tree row node.
 *
 * <p>Holding this Turboism-owned object on UI tree nodes avoids touching native model sources and
 * lets renderer and interaction bridges recognize synthetic rows in constant time.</p>
 */
public final class DeformerTreeSyntheticEntry {

    private static final String BADGE_OPEN = " [";
    private static final String BADGE_CLOSE = "]";

    private final String pluginId;
    private final DeformerTreeCustomObject object;
    private final DeformerTreeCustomObjectType type;
    private final Icon icon;

    /**
     * Creates a synthetic row payload and pre-builds its Swing icon when provided.
     *
     * @param pluginId owning plugin identifier
     * @param object immutable custom object snapshot
     * @param type registered custom object type definition
     */
    public DeformerTreeSyntheticEntry(
            final String pluginId, final DeformerTreeCustomObject object, final DeformerTreeCustomObjectType type) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.object = Objects.requireNonNull(object, "object");
        this.type = Objects.requireNonNull(type, "type");
        this.icon = buildIcon(object.iconOverride().or(type::defaultIcon).orElse(null));
    }

    /**
     * Returns the owning plugin identifier.
     *
     * @return owning plugin identifier
     */
    public String pluginId() {
        return pluginId;
    }

    /**
     * Returns the custom object snapshot.
     *
     * @return custom object snapshot
     */
    public DeformerTreeCustomObject object() {
        return object;
    }

    /**
     * Returns the registered custom object type.
     *
     * @return registered custom object type
     */
    public DeformerTreeCustomObjectType type() {
        return type;
    }

    /**
     * Returns the pre-built Swing icon for this row, or {@code null} if none is supplied.
     *
     * @return pre-built Swing icon, or {@code null}
     */
    public Icon icon() {
        return icon;
    }

    /**
     * Returns the formatted row text including any non-empty status badge.
     *
     * @return formatted row label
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
