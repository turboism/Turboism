package dev.turboism.mapping.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.sdk.ui.PaletteTabInfo;
import org.junit.jupiter.api.Test;

/** Verifies native Cubism palette IDs classify into their expected SDK semantic kinds. */
class CubismPaletteHostProfileTest {

    @Test
    void classifiesNativeAndCustomPaletteIds() {
        assertEquals(
                PaletteTabInfo.Kind.PROJECT, CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Project", false));
        assertEquals(
                PaletteTabInfo.Kind.PARTS, CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Parts", false));
        assertEquals(
                PaletteTabInfo.Kind.DEFORMER,
                CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Deformer", false));
        assertEquals(
                PaletteTabInfo.Kind.PARAMETER, CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Param", false));
        assertEquals(
                PaletteTabInfo.Kind.PARAMETER_INSPECTOR,
                CubismPaletteHostProfile.classifyPaletteKind("com.live2d.ParamIns", false));
        assertEquals(
                PaletteTabInfo.Kind.INSPECTOR,
                CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Inspector", false));
        assertEquals(
                PaletteTabInfo.Kind.TOOL_DETAILS,
                CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Tool", false));
        assertEquals(PaletteTabInfo.Kind.LOG, CubismPaletteHostProfile.classifyPaletteKind("com.live2d.Log", false));
        assertEquals(
                PaletteTabInfo.Kind.CUSTOM,
                CubismPaletteHostProfile.classifyPaletteKind("turboism:core:turboism.panel.main", true));
        assertEquals(
                PaletteTabInfo.Kind.OTHER,
                CubismPaletteHostProfile.classifyPaletteKind("com.live2d.ui.window.CFrameProject", false));
        assertEquals(PaletteTabInfo.Kind.OTHER, CubismPaletteHostProfile.classifyPaletteKind(null, false));
        assertEquals(
                java.util.List.of(
                        "com.live2d.Project",
                        "com.live2d.Parts",
                        "com.live2d.Deformer",
                        "com.live2d.Param",
                        "com.live2d.ParamIns",
                        "com.live2d.Inspector",
                        "com.live2d.Tool",
                        "com.live2d.Log",
                        "com.live2d.Scene",
                        "com.live2d.Timeline",
                        "com.live2d.Outliner",
                        "com.live2d.Resource",
                        "com.live2d.Library"),
                CubismPaletteHostProfile.knownNativePaletteIds());
    }
}
