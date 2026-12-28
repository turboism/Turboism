package dev.turboism.ui.resource;

import dev.turboism.sdk.ui.resource.CubismIcon;
import java.util.Objects;

/**
 * Runtime-only presentation key for the reviewed native Cubism icon family.
 *
 * @param icon the icon
 * @param theme the theme
 * @param scalePercent the scale percent
 * @param disabled whether disabled is enabled
 */
public record NativeIconVariant(CubismIcon icon, Theme theme, int scalePercent, boolean disabled) {

    private static final int BASE_SIZE_16 = 16;
    private static final int BASE_SIZE_24 = 24;
    private static final int FILE_SIZE_32 = 32;
    private static final int FILE_SIZE_48 = 48;
    private static final int FILE_SIZE_64 = 64;
    private static final int SCALE_100 = 100;
    private static final int SCALE_125 = 125;
    private static final int SCALE_150 = 150;
    private static final int SCALE_200 = 200;
    private static final int SCALE_STEP = 25;

    /** Reviewed icon theme variant; the catalog ships light and dark sheets. */
    public enum Theme {
        /** Light. */
        LIGHT,
        /** Dark. */
        DARK
    }

    /**
     * Creates a new {@code NativeIconVariant} instance.
     *
     * @param icon the icon
     * @param theme the theme
     * @param scalePercent the scale percent
     * @param disabled whether disabled is enabled
     */
    public NativeIconVariant {
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(theme, "theme");
        if (scalePercent < SCALE_100 || scalePercent > SCALE_200 || scalePercent % SCALE_STEP != 0) {
            throw new IllegalArgumentException("scalePercent must be 100, 125, 150, 175 or 200");
        }
    }

    int physicalSize() {
        return switch (icon) {
            case ART_MESH, WARP_DEFORMER, ROTATION_DEFORMER, PART, LOCK, LOCK_PLACEHOLDER, SCENE, TREE ->
                BASE_SIZE_16 * scalePercent / SCALE_100;
            case PARAMETER, PARAMETER_INSPECTOR, INSPECTOR, LOG, TIMELINE -> BASE_SIZE_24 * scalePercent / SCALE_100;
            case RESOURCE -> BASE_SIZE_16;
            case PROJECT ->
                scalePercent <= SCALE_125 ? FILE_SIZE_32 : scalePercent == SCALE_150 ? FILE_SIZE_48 : FILE_SIZE_64;
        };
    }

    String resourcePath() {
        if (icon == CubismIcon.RESOURCE) {
            return "res/image/icon/palette/project/icon16_part.png";
        }
        if (icon == CubismIcon.PROJECT) {
            return switch (physicalSize()) {
                case FILE_SIZE_32 -> "res/image/icon/fileIcon/Cubism_Modeler [ 32 x 32].png";
                case FILE_SIZE_48 -> "res/image/icon/fileIcon/Cubism_Modeler [ 48 x 48 ].png";
                default -> "res/image/icon/fileIcon/Cubism_Modeler [ 64 x 64] .png";
            };
        }
        final String prefix =
                switch (icon) {
                    case ART_MESH -> "Artmesh-Colored_16x16_";
                    case WARP_DEFORMER -> "WarpDef-Colored_16x16_";
                    case ROTATION_DEFORMER -> "RotDef-Colored_16x16_";
                    case PART -> "Folder-Colored_16x16_";
                    case LOCK -> "Lock_16x16_";
                    case LOCK_PLACEHOLDER -> "None_16x16_";
                    case PARAMETER -> "ParamKFmAdd3_24x24_";
                    case PARAMETER_INSPECTOR -> "ParamKFmSolo_24x24_";
                    case INSPECTOR -> "Menu_24x24_";
                    case SCENE -> "Scene-Colored_16x16_";
                    case TIMELINE -> "ShowTimeline_24x24_";
                    case LOG -> "FilterText_24x24_";
                    case TREE -> "TreeView_16x16_";
                    case PROJECT, RESOURCE -> throw new AssertionError("unreachable");
                };
        return "res/image_" + (theme == Theme.LIGHT ? "light" : "dark") + "/icons/" + prefix
                + (disabled ? "Disabled" : "Default") + ".scale-" + scalePercent + ".png";
    }
}
