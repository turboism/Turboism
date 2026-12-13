package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.ui.PaletteTabInfo;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Maps native Cubism palette IDs and custom Turboism tabs to vertical-toolbar icon paths.
 */
final class PaletteIconCatalog {

    static final String ICON_WARP_DEFORMER = "native:WARP_DEFORMER";
    static final String ICON_ART_MESH = "native:ART_MESH";
    static final String ICON_PART = "native:PART";
    static final String ICON_PROJECT = "native:PROJECT";
    static final String ICON_PARAM = "native:PARAMETER";
    static final String ICON_INSPECTOR = "native:INSPECTOR";
    static final String ICON_SCENE = "native:SCENE";
    static final String ICON_TIMELINE = "native:TIMELINE";
    static final String ICON_LOG = "native:LOG";
    static final String ICON_TREE = "native:TREE";
    static final String ICON_TOOL_DETAILS = "icons/tool-details.png";
    static final String ICON_TURBOISM = "builtin:turboism";

    private static final String PALETTE_DEFORMER = "com.live2d.Deformer";
    private static final String PALETTE_PARTS = "com.live2d.Parts";
    private static final String PALETTE_PARAM = "com.live2d.Param";
    private static final String PALETTE_PARAM_INS = "com.live2d.ParamIns";
    private static final String PALETTE_TOOL = "com.live2d.Tool";
    private static final String PALETTE_INSPECTOR = "com.live2d.Inspector";
    private static final String PALETTE_SCENE = "com.live2d.Scene";
    private static final String PALETTE_TIMELINE = "com.live2d.Timeline";
    private static final String PALETTE_LOG = "com.live2d.Log";
    private static final String PALETTE_PROJECT = "com.live2d.Project";
    private static final String PALETTE_RESOURCE = "com.live2d.Resource";
    private static final String PALETTE_LIBRARY = "com.live2d.Library";
    private static final String PALETTE_OUTLINER = "com.live2d.Outliner";
    private static final String CUSTOM_PREFIX = "turboism:";
    private static final String BUTTON_ID_PREFIX = "tab-";

    private static final int OTHER_NATIVE_ORDER = 80;
    private static final int CUSTOM_TAB_ORDER = 100;
    private static final Map<String, Integer> TAB_ORDER = Map.ofEntries(
            Map.entry(PALETTE_PROJECT, 10),
            Map.entry(PALETTE_PARTS, 20),
            Map.entry(PALETTE_DEFORMER, 30),
            Map.entry(PALETTE_PARAM, 40),
            Map.entry(PALETTE_PARAM_INS, 45),
            Map.entry(PALETTE_INSPECTOR, 50),
            Map.entry(PALETTE_TOOL, 60),
            Map.entry(PALETTE_LOG, 70));

    private static final Map<String, String> NATIVE_ICONS = Map.ofEntries(
            Map.entry(PALETTE_DEFORMER, ICON_WARP_DEFORMER),
            Map.entry(PALETTE_PARTS, ICON_PART),
            Map.entry(PALETTE_PARAM, ICON_PARAM),
            Map.entry(PALETTE_PARAM_INS, ICON_PARAM),
            Map.entry(PALETTE_TOOL, ICON_TOOL_DETAILS),
            Map.entry(PALETTE_INSPECTOR, ICON_INSPECTOR),
            Map.entry(PALETTE_SCENE, ICON_SCENE),
            Map.entry(PALETTE_TIMELINE, ICON_TIMELINE),
            Map.entry(PALETTE_LOG, ICON_LOG),
            Map.entry(PALETTE_PROJECT, ICON_PROJECT),
            Map.entry(PALETTE_RESOURCE, ICON_PART),
            Map.entry(PALETTE_LIBRARY, ICON_PART),
            Map.entry(PALETTE_OUTLINER, ICON_TREE));

    private PaletteIconCatalog() {}

    /** Resolves the vertical-toolbar icon resource path for a native or custom palette tab. */
    static String iconPathFor(final PaletteTabInfo tab) {
        Objects.requireNonNull(tab, "tab");
        if (tab.custom() || tab.paletteId().startsWith(CUSTOM_PREFIX)) {
            return ICON_TURBOISM;
        }
        return NATIVE_ICONS.getOrDefault(tab.paletteId(), ICON_TREE);
    }

    /** Orders discovered tabs into the fixed vertical-strip sequence, placing custom tabs last. */
    static List<PaletteTabInfo> sortTabs(final List<PaletteTabInfo> tabs) {
        Objects.requireNonNull(tabs, "tabs");
        return tabs.stream()
                .sorted(Comparator.comparingInt(PaletteIconCatalog::orderFor))
                .toList();
    }

    private static int orderFor(final PaletteTabInfo tab) {
        if (tab.custom() || tab.paletteId().startsWith(CUSTOM_PREFIX)) {
            return CUSTOM_TAB_ORDER;
        }
        return TAB_ORDER.getOrDefault(tab.paletteId(), OTHER_NATIVE_ORDER);
    }

    /** Produces a colon-free, deterministic button ID safe for vertical-toolbar placement targets. */
    static String buttonIdFor(final String paletteId) {
        Objects.requireNonNull(paletteId, "paletteId");
        final StringBuilder sanitized = new StringBuilder(BUTTON_ID_PREFIX);
        for (int index = 0; index < paletteId.length(); index++) {
            final char ch = paletteId.charAt(index);
            if ((ch >= 'a' && ch <= 'z')
                    || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '-'
                    || ch == '_') {
                sanitized.append(ch);
            } else {
                sanitized.append('_');
            }
        }
        return sanitized.toString();
    }
}
