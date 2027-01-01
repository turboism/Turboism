package dev.turboism.mapping.profile;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.sdk.ui.PaletteTabInfo;
import java.util.List;

/**
 * Host palette anchors the palette filters and the parameter menu match at runtime.
 *
 * <p>The anchors are host facts, not plugin vocabulary, so they live in the reviewed
 * {@code palette-host} table and this profile publishes them. The table declares one block for
 * every reviewed generation, so a newly reviewed release inherits the same anchors without a Java
 * edit. The palette filters keep the original constant names, so no downstream call site changes.</p>
 */
public final class CubismPaletteHostProfile {
    private CubismPaletteHostProfile() {}

    /** Reviewed table that states the palette host anchors. */
    private static final String TABLE = "palette-host";

    /** Table value naming the frame class prefix every Editor palette window carries. */
    private static final String FRAME_PREFIX_ID = "framePrefix";

    /** Table value naming the native palette identifier prefix. */
    private static final String PALETTE_ID_PREFIX_ID = "paletteIdPrefix";

    /** Table value naming the deformer palette tree-table class prefix. */
    private static final String DEFORMER_TABLE_PREFIX_ID = "deformerTablePrefix";

    private static final String PARTS_TABLE_PREFIX_ID = "partsTablePrefix";

    /** Table value naming the scene palette listener class. */
    private static final String SCENE_LISTENER_CLASS_ID = "sceneListenerClass";

    /** Table value naming the parameter palette folder row class. */
    private static final String PARAMETER_FOLDER_CLASS_ID = "parameterFolderClass";

    /** Table value naming the parameter palette value row class. */
    private static final String PARAMETER_ROW_CLASS_ID = "parameterRowClass";

    /** Table value naming the deformer palette tree node class. */
    private static final String DEFORMER_NODE_CLASS_ID = "deformerNodeClass";

    /** Table value naming the method descriptor of the parameter row context menu. */
    private static final String PARAMETER_MENU_DESCRIPTOR_ID = "parameterMenuDescriptor";

    /** Frame prefix. */
    public static final String FRAME_PREFIX = ReviewedResourceTable.baselineValue(TABLE, FRAME_PREFIX_ID);
    /** Palette id prefix. */
    public static final String PALETTE_ID_PREFIX = ReviewedResourceTable.baselineValue(TABLE, PALETTE_ID_PREFIX_ID);
    /** Deformer table prefix. */
    public static final String DEFORMER_TABLE_PREFIX =
            ReviewedResourceTable.baselineValue(TABLE, DEFORMER_TABLE_PREFIX_ID);
    /** Parts table prefix. */
    public static final String PARTS_TABLE_PREFIX = ReviewedResourceTable.baselineValue(TABLE, PARTS_TABLE_PREFIX_ID);
    /** Scene listener class. */
    public static final String SCENE_LISTENER_CLASS =
            ReviewedResourceTable.baselineValue(TABLE, SCENE_LISTENER_CLASS_ID);
    /** Parameter folder class. */
    public static final String PARAMETER_FOLDER_CLASS =
            ReviewedResourceTable.baselineValue(TABLE, PARAMETER_FOLDER_CLASS_ID);
    /** Parameter row class. */
    public static final String PARAMETER_ROW_CLASS = ReviewedResourceTable.baselineValue(TABLE, PARAMETER_ROW_CLASS_ID);
    /** Deformer node class. */
    public static final String DEFORMER_NODE_CLASS = ReviewedResourceTable.baselineValue(TABLE, DEFORMER_NODE_CLASS_ID);
    /** Parameter menu descriptor. */
    public static final String PARAMETER_MENU_DESCRIPTOR =
            ReviewedResourceTable.baselineValue(TABLE, PARAMETER_MENU_DESCRIPTOR_ID);

    private static final List<String> KNOWN_NATIVE_PALETTE_IDS = List.of(
            PALETTE_ID_PREFIX + "Project",
            PALETTE_ID_PREFIX + "Parts",
            PALETTE_ID_PREFIX + "Deformer",
            PALETTE_ID_PREFIX + "Param",
            PALETTE_ID_PREFIX + "ParamIns",
            PALETTE_ID_PREFIX + "Inspector",
            PALETTE_ID_PREFIX + "Tool",
            PALETTE_ID_PREFIX + "Log",
            PALETTE_ID_PREFIX + "Scene",
            PALETTE_ID_PREFIX + "Timeline",
            PALETTE_ID_PREFIX + "Outliner",
            PALETTE_ID_PREFIX + "Resource",
            PALETTE_ID_PREFIX + "Library");

    /**
     * Returns all known native Cubism palette IDs so closed tabs stay accessible in the flyout strip.
     *
     * @return the known native palette ids
     */
    public static List<String> knownNativePaletteIds() {
        return KNOWN_NATIVE_PALETTE_IDS;
    }

    /**
     * Classifies a host palette ID into an SDK-safe semantic kind without leaking host prefixes.
     *
     * @param paletteId the palette id
     * @param custom whether custom is enabled
     * @return the classify palette kind
     */
    public static PaletteTabInfo.Kind classifyPaletteKind(final String paletteId, final boolean custom) {
        if (custom) {
            return PaletteTabInfo.Kind.CUSTOM;
        }
        if (paletteId == null || !paletteId.startsWith(PALETTE_ID_PREFIX)) {
            return PaletteTabInfo.Kind.OTHER;
        }
        return switch (paletteId.substring(PALETTE_ID_PREFIX.length())) {
            case "Project" -> PaletteTabInfo.Kind.PROJECT;
            case "Parts" -> PaletteTabInfo.Kind.PARTS;
            case "Deformer" -> PaletteTabInfo.Kind.DEFORMER;
            case "Param" -> PaletteTabInfo.Kind.PARAMETER;
            case "ParamIns" -> PaletteTabInfo.Kind.PARAMETER_INSPECTOR;
            case "Inspector" -> PaletteTabInfo.Kind.INSPECTOR;
            case "Tool" -> PaletteTabInfo.Kind.TOOL_DETAILS;
            case "Log" -> PaletteTabInfo.Kind.LOG;
            case "Scene" -> PaletteTabInfo.Kind.SCENE;
            case "Timeline" -> PaletteTabInfo.Kind.TIMELINE;
            case "Outliner" -> PaletteTabInfo.Kind.OUTLINER;
            case "Resource" -> PaletteTabInfo.Kind.RESOURCE;
            case "Library" -> PaletteTabInfo.Kind.LIBRARY;
            default -> PaletteTabInfo.Kind.OTHER;
        };
    }
}
