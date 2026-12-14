package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.PaletteTabInfo.Kind;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Maps semantic palette kinds and custom Turboism tabs to vertical-toolbar icon paths and order.
 */
final class PaletteIconCatalog {

    static final String ICON_WARP_DEFORMER = "native:WARP_DEFORMER";
    static final String ICON_ART_MESH = "native:ART_MESH";
    static final String ICON_PART = "native:PART";
    static final String ICON_PROJECT = "native:PROJECT";
    static final String ICON_PARAM = "native:PARAMETER";
    static final String ICON_PARAM_INSPECTOR = "native:PARAMETER_INSPECTOR";
    static final String ICON_INSPECTOR = "native:INSPECTOR";
    static final String ICON_RESOURCE = "native:RESOURCE";
    static final String ICON_SCENE = "native:SCENE";
    static final String ICON_TIMELINE = "native:TIMELINE";
    static final String ICON_LOG = "native:LOG";
    static final String ICON_TREE = "native:TREE";
    static final String ICON_TOOL_DETAILS = "icons/tool-details.png";
    static final String ICON_PERF_STATS = "icons/perf-stats.png";
    static final String ICON_TURBOISM = "builtin:turboism";

    private static final int ORDER_PROJECT = 10;
    private static final int ORDER_PARTS = 20;
    private static final int ORDER_DEFORMER = 30;
    private static final int ORDER_PARAMETER = 40;
    private static final int ORDER_PARAMETER_INSPECTOR = 45;
    private static final int ORDER_INSPECTOR = 50;
    private static final int ORDER_TOOL_DETAILS = 60;
    private static final int ORDER_LOG = 70;
    private static final int ORDER_OTHER_NATIVE = 80;
    private static final int ORDER_TURBOISM_MAIN = 90;
    private static final int ORDER_CUSTOM = 100;
    private static final String CUSTOM_PREFIX = "turboism:";
    private static final String PERF_STATS_PALETTE_PREFIX = "turboism:dev.turboism.plugin.perf-stats:";
    private static final String TURBOISM_MAIN_PANEL_SUFFIX = ":turboism.panel.main";
    private static final String BUTTON_ID_PREFIX = "tab-";

    private PaletteIconCatalog() {}

    /** Resolves the vertical-toolbar icon resource path for a native or custom palette tab. */
    static String iconPathFor(final PaletteTabInfo tab) {
        Objects.requireNonNull(tab, "tab");
        if (tab.paletteId().startsWith(PERF_STATS_PALETTE_PREFIX)) {
            return ICON_PERF_STATS;
        }
        if (tab.custom() || tab.kind() == Kind.CUSTOM || tab.paletteId().startsWith(CUSTOM_PREFIX)) {
            return ICON_TURBOISM;
        }
        return switch (tab.kind()) {
            case PROJECT -> ICON_PROJECT;
            case PARTS -> ICON_PART;
            case RESOURCE, LIBRARY -> ICON_RESOURCE;
            case DEFORMER -> ICON_WARP_DEFORMER;
            case PARAMETER -> ICON_PARAM;
            case PARAMETER_INSPECTOR -> ICON_PARAM_INSPECTOR;
            case INSPECTOR -> ICON_INSPECTOR;
            case TOOL_DETAILS -> ICON_TOOL_DETAILS;
            case LOG -> ICON_LOG;
            case SCENE -> ICON_SCENE;
            case TIMELINE -> ICON_TIMELINE;
            case OUTLINER, OTHER -> ICON_TREE;
            case CUSTOM -> ICON_TURBOISM;
        };
    }

    /** Orders discovered tabs into the fixed vertical-strip sequence, placing custom tabs last. */
    static List<PaletteTabInfo> sortTabs(final List<PaletteTabInfo> tabs) {
        Objects.requireNonNull(tabs, "tabs");
        return tabs.stream()
                .sorted(Comparator.comparingInt(PaletteIconCatalog::orderFor))
                .toList();
    }

    private static int orderFor(final PaletteTabInfo tab) {
        if (tab.paletteId().endsWith(TURBOISM_MAIN_PANEL_SUFFIX)) {
            return ORDER_TURBOISM_MAIN;
        }
        if (tab.custom() || tab.kind() == Kind.CUSTOM || tab.paletteId().startsWith(CUSTOM_PREFIX)) {
            return ORDER_CUSTOM;
        }
        return switch (tab.kind()) {
            case PROJECT -> ORDER_PROJECT;
            case PARTS -> ORDER_PARTS;
            case DEFORMER -> ORDER_DEFORMER;
            case PARAMETER -> ORDER_PARAMETER;
            case PARAMETER_INSPECTOR -> ORDER_PARAMETER_INSPECTOR;
            case INSPECTOR -> ORDER_INSPECTOR;
            case TOOL_DETAILS -> ORDER_TOOL_DETAILS;
            case LOG -> ORDER_LOG;
            case SCENE, TIMELINE, OUTLINER, RESOURCE, LIBRARY, OTHER -> ORDER_OTHER_NATIVE;
            case CUSTOM -> ORDER_CUSTOM;
        };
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
