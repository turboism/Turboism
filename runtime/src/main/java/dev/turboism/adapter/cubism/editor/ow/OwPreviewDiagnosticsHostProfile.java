package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from
 * {@code target-classes/ow-preview-diagnostics.json} via {@link CubismVersionAdapter}.
 */
final class OwPreviewDiagnosticsHostProfile {

    static final String TABLE = "ow-preview-diagnostics";
    static final String GEN_V1 = "v1";
    static final String GEN_V2 = "v2";

    private static final CubismVersionAdapter<OwPreviewDiagnosticsHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwPreviewDiagnosticsHostProfile::new);

    private final String version;
    private final String previewGeneration;
    private final boolean cameraScaleWriteSupported;
    private final boolean cameraScaleReadSupported;
    private final boolean showFullModelSupported;
    private final boolean centerCameraSupported;
    private final boolean clearMouseMotionSupported;
    private final boolean backgroundColorSupported;
    private final boolean translucentBackgroundColorSupported;
    private final boolean translucentModeSupported;
    private final boolean fpsSupported;
    private final boolean cameraScaleListenerSupported;
    private final boolean statisticsSupported;
    private final boolean offscreenDepthSupported;
    private final boolean renderOrderSupported;

    private final String previewWidgetClass;
    private final String previewWidgetInternalName;
    private final String previewCameraManagerGetter;
    private final String previewCameraManagerField;
    private final String previewSetCameraScaleMethod;
    private final String previewGetCameraScaleMethod;
    private final String previewShowFullModelMethod;
    private final String previewCenterCameraMethod;
    private final String previewClearMouseMotionMethod;
    private final String previewSetNormalBgColorMethod;
    private final String previewGetNormalBgColorMethod;
    private final String previewSetTranslucentBgColorMethod;
    private final String previewGetTranslucentBgColorMethod;
    private final String previewGetCurrentBgColorMethod;
    private final String previewSetTranslucentMethod;
    private final String previewGetTranslucentMethod;
    private final String previewTranslucentField;
    private final String previewSetFpsMethod;
    private final String previewSetOnCameraScaleChangedMethod;
    private final String previewSetOnCameraScaleChangedDescriptor;

    private final String cameraManagerClass;
    private final String cameraManagerSetScaleMethod;
    private final String cameraManagerGetViewportRectMethod;
    private final String cameraManagerCenterCanvasMethod;
    private final String cameraManagerRemoveOnCameraScaleChangedMethod;
    private final String rectGetCenterMethod;

    private final String colorClass;
    private final String colorGetRed255Method;
    private final String colorGetGreen255Method;
    private final String colorGetBlue255Method;
    private final String colorGetAlpha255Method;

    private final String kotlinFunction1Class;
    private final String kotlinUnitClass;
    private final String kotlinUnitInstanceField;

    private final String projectClass;
    private final String projectModelPathGetter;
    private final String projectModelPathSetter;
    private final String projectModelNameGetter;
    private final String projectDirtyGetter;
    private final String projectDirtySetter;
    private final String projectSaveExeMethod;
    private final String projectModelGetter;

    private final String modelSdkClass;
    private final String modelSdkGetCoreModelMethod;
    private final String modelCanvasWidthGetter;
    private final String modelCanvasHeightGetter;
    private final String coreModelGetParametersMethod;
    private final String coreModelGetPartsMethod;
    private final String coreModelGetDrawablesMethod;
    private final String coreModelGetRenderOrdersMethod;
    private final String coreModelGetOffscreenViewsMethod;
    private final String coreItemGetIdMethod;
    private final String coreOffscreenGetRefPartIndexMethod;
    private final String corePartGetParentPartIndexMethod;
    private final String corePartGetOffscreenIndicesMethod;

    private final String viewerMainFrameGetter;
    private final String mainFrameSettingGetter;
    private final String settingWidgetCurSettingGetter;
    private final String settingHolderWidgetGetter;
    private final String modelSettingStatisticsGetter;
    private final String modelSettingStatisticsField;

    private final String statisticsWidgetClass;
    private final String statisticsGetMethod;
    private final String statisticsGetOffscreenDepthMethod;
    private final String renderOrderWidgetClass;
    private final String renderOrderGetModelViewMethod;
    private final String renderOrderGetTableDataMethod;
    private final String modelSettingClass;

    private OwPreviewDiagnosticsHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.previewGeneration = facts.value("previewGeneration");
        this.cameraScaleWriteSupported = Boolean.parseBoolean(facts.value("cameraScaleWriteSupported"));
        this.cameraScaleReadSupported = Boolean.parseBoolean(facts.value("cameraScaleReadSupported"));
        this.showFullModelSupported = Boolean.parseBoolean(facts.value("showFullModelSupported"));
        this.centerCameraSupported = Boolean.parseBoolean(facts.value("centerCameraSupported"));
        this.clearMouseMotionSupported = Boolean.parseBoolean(facts.value("clearMouseMotionSupported"));
        this.backgroundColorSupported = Boolean.parseBoolean(facts.value("backgroundColorSupported"));
        this.translucentBackgroundColorSupported =
                Boolean.parseBoolean(facts.value("translucentBackgroundColorSupported"));
        this.translucentModeSupported = Boolean.parseBoolean(facts.value("translucentModeSupported"));
        this.fpsSupported = Boolean.parseBoolean(facts.value("fpsSupported"));
        this.cameraScaleListenerSupported = Boolean.parseBoolean(facts.value("cameraScaleListenerSupported"));
        this.statisticsSupported = Boolean.parseBoolean(facts.value("statisticsSupported"));
        this.offscreenDepthSupported = Boolean.parseBoolean(facts.value("offscreenDepthSupported"));
        this.renderOrderSupported = Boolean.parseBoolean(facts.value("renderOrderSupported"));

        this.previewWidgetClass = facts.value("previewWidgetClass");
        this.previewWidgetInternalName = facts.value("previewWidgetInternalName");
        this.previewCameraManagerGetter = all.get("previewCameraManagerGetter");
        this.previewCameraManagerField = all.get("previewCameraManagerField");
        this.previewSetCameraScaleMethod = all.get("previewSetCameraScaleMethod");
        this.previewGetCameraScaleMethod = all.get("previewGetCameraScaleMethod");
        this.previewShowFullModelMethod = all.get("previewShowFullModelMethod");
        this.previewCenterCameraMethod = all.get("previewCenterCameraMethod");
        this.previewClearMouseMotionMethod = facts.value("previewClearMouseMotionMethod");
        this.previewSetNormalBgColorMethod = facts.value("previewSetNormalBgColorMethod");
        this.previewGetNormalBgColorMethod = all.get("previewGetNormalBgColorMethod");
        this.previewSetTranslucentBgColorMethod = facts.value("previewSetTranslucentBgColorMethod");
        this.previewGetTranslucentBgColorMethod = all.get("previewGetTranslucentBgColorMethod");
        this.previewGetCurrentBgColorMethod = all.get("previewGetCurrentBgColorMethod");
        this.previewSetTranslucentMethod = facts.value("previewSetTranslucentMethod");
        this.previewGetTranslucentMethod = all.get("previewGetTranslucentMethod");
        this.previewTranslucentField = all.get("previewTranslucentField");
        this.previewSetFpsMethod = all.get("previewSetFpsMethod");
        this.previewSetOnCameraScaleChangedMethod = all.get("previewSetOnCameraScaleChangedMethod");
        this.previewSetOnCameraScaleChangedDescriptor = all.get("previewSetOnCameraScaleChangedDescriptor");

        this.cameraManagerClass = facts.value("cameraManagerClass");
        this.cameraManagerSetScaleMethod = facts.value("cameraManagerSetScaleMethod");
        this.cameraManagerGetViewportRectMethod = facts.value("cameraManagerGetViewportRectMethod");
        this.cameraManagerCenterCanvasMethod = facts.value("cameraManagerCenterCanvasMethod");
        this.cameraManagerRemoveOnCameraScaleChangedMethod =
                facts.value("cameraManagerRemoveOnCameraScaleChangedMethod");
        this.rectGetCenterMethod = facts.value("rectGetCenterMethod");

        this.colorClass = facts.value("colorClass");
        this.colorGetRed255Method = facts.value("colorGetRed255Method");
        this.colorGetGreen255Method = facts.value("colorGetGreen255Method");
        this.colorGetBlue255Method = facts.value("colorGetBlue255Method");
        this.colorGetAlpha255Method = facts.value("colorGetAlpha255Method");

        this.kotlinFunction1Class = facts.value("kotlinFunction1Class");
        this.kotlinUnitClass = facts.value("kotlinUnitClass");
        this.kotlinUnitInstanceField = facts.value("kotlinUnitInstanceField");

        this.projectClass = facts.value("projectClass");
        this.projectModelPathGetter = facts.value("projectModelPathGetter");
        this.projectModelPathSetter = facts.value("projectModelPathSetter");
        this.projectModelNameGetter = facts.value("projectModelNameGetter");
        this.projectDirtyGetter = facts.value("projectDirtyGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.projectSaveExeMethod = facts.value("projectSaveExeMethod");
        this.projectModelGetter = facts.value("projectModelGetter");

        this.modelSdkClass = facts.value("modelSdkClass");
        this.modelSdkGetCoreModelMethod = facts.value("modelSdkGetCoreModelMethod");
        this.modelCanvasWidthGetter = facts.value("modelCanvasWidthGetter");
        this.modelCanvasHeightGetter = facts.value("modelCanvasHeightGetter");
        this.coreModelGetParametersMethod = facts.value("coreModelGetParametersMethod");
        this.coreModelGetPartsMethod = facts.value("coreModelGetPartsMethod");
        this.coreModelGetDrawablesMethod = facts.value("coreModelGetDrawablesMethod");
        this.coreModelGetRenderOrdersMethod = all.get("coreModelGetRenderOrdersMethod");
        this.coreModelGetOffscreenViewsMethod = all.get("coreModelGetOffscreenViewsMethod");
        this.coreItemGetIdMethod = facts.value("coreItemGetIdMethod");
        this.coreOffscreenGetRefPartIndexMethod = all.get("coreOffscreenGetRefPartIndexMethod");
        this.corePartGetParentPartIndexMethod = facts.value("corePartGetParentPartIndexMethod");
        this.corePartGetOffscreenIndicesMethod = all.get("corePartGetOffscreenIndicesMethod");

        this.viewerMainFrameGetter = facts.value("viewerMainFrameGetter");
        this.mainFrameSettingGetter = facts.value("mainFrameSettingGetter");
        this.settingWidgetCurSettingGetter = facts.value("settingWidgetCurSettingGetter");
        this.settingHolderWidgetGetter = facts.value("settingHolderWidgetGetter");
        this.modelSettingStatisticsGetter = all.get("modelSettingStatisticsGetter");
        this.modelSettingStatisticsField = facts.value("modelSettingStatisticsField");

        this.statisticsWidgetClass = facts.value("statisticsWidgetClass");
        this.statisticsGetMethod = facts.value("statisticsGetMethod");
        this.statisticsGetOffscreenDepthMethod = all.get("statisticsGetOffscreenDepthMethod");
        this.renderOrderWidgetClass = all.get("renderOrderWidgetClass");
        this.renderOrderGetModelViewMethod = all.get("renderOrderGetModelViewMethod");
        this.renderOrderGetTableDataMethod = all.get("renderOrderGetTableDataMethod");
        this.modelSettingClass = facts.value("modelSettingClass");
    }

    static Optional<OwPreviewDiagnosticsHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwPreviewDiagnosticsHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "OW Preview & Diagnostics host profile is not reviewed for version: " + version));
    }

    static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    String version() {
        return version;
    }

    boolean isLegacyPreview() {
        return GEN_V1.equals(previewGeneration);
    }

    boolean isModernPreview() {
        return GEN_V2.equals(previewGeneration);
    }

    boolean cameraScaleWriteSupported() {
        return cameraScaleWriteSupported;
    }

    boolean cameraScaleReadSupported() {
        return cameraScaleReadSupported;
    }

    boolean showFullModelSupported() {
        return showFullModelSupported;
    }

    boolean centerCameraSupported() {
        return centerCameraSupported;
    }

    boolean clearMouseMotionSupported() {
        return clearMouseMotionSupported;
    }

    boolean backgroundColorSupported() {
        return backgroundColorSupported;
    }

    boolean translucentBackgroundColorSupported() {
        return translucentBackgroundColorSupported;
    }

    boolean translucentModeSupported() {
        return translucentModeSupported;
    }

    boolean fpsSupported() {
        return fpsSupported;
    }

    boolean cameraScaleListenerSupported() {
        return cameraScaleListenerSupported;
    }

    boolean statisticsSupported() {
        return statisticsSupported;
    }

    boolean offscreenDepthSupported() {
        return offscreenDepthSupported;
    }

    boolean renderOrderSupported() {
        return renderOrderSupported;
    }

    String previewWidgetClass() {
        return previewWidgetClass;
    }

    String previewWidgetInternalName() {
        return previewWidgetInternalName;
    }

    String previewCameraManagerGetter() {
        return previewCameraManagerGetter;
    }

    String previewCameraManagerField() {
        return previewCameraManagerField;
    }

    String previewSetCameraScaleMethod() {
        return previewSetCameraScaleMethod;
    }

    String previewGetCameraScaleMethod() {
        return previewGetCameraScaleMethod;
    }

    String previewShowFullModelMethod() {
        return previewShowFullModelMethod;
    }

    String previewCenterCameraMethod() {
        return previewCenterCameraMethod;
    }

    String previewClearMouseMotionMethod() {
        return previewClearMouseMotionMethod;
    }

    String previewSetNormalBgColorMethod() {
        return previewSetNormalBgColorMethod;
    }

    String previewGetNormalBgColorMethod() {
        return previewGetNormalBgColorMethod;
    }

    String previewSetTranslucentBgColorMethod() {
        return previewSetTranslucentBgColorMethod;
    }

    String previewGetTranslucentBgColorMethod() {
        return previewGetTranslucentBgColorMethod;
    }

    String previewGetCurrentBgColorMethod() {
        return previewGetCurrentBgColorMethod;
    }

    String previewSetTranslucentMethod() {
        return previewSetTranslucentMethod;
    }

    String previewGetTranslucentMethod() {
        return previewGetTranslucentMethod;
    }

    String previewTranslucentField() {
        return previewTranslucentField;
    }

    String previewSetFpsMethod() {
        return previewSetFpsMethod;
    }

    String previewSetOnCameraScaleChangedMethod() {
        return previewSetOnCameraScaleChangedMethod;
    }

    String previewSetOnCameraScaleChangedDescriptor() {
        return previewSetOnCameraScaleChangedDescriptor;
    }

    String cameraManagerClass() {
        return cameraManagerClass;
    }

    String cameraManagerSetScaleMethod() {
        return cameraManagerSetScaleMethod;
    }

    String cameraManagerGetViewportRectMethod() {
        return cameraManagerGetViewportRectMethod;
    }

    String cameraManagerCenterCanvasMethod() {
        return cameraManagerCenterCanvasMethod;
    }

    String cameraManagerRemoveOnCameraScaleChangedMethod() {
        return cameraManagerRemoveOnCameraScaleChangedMethod;
    }

    String rectGetCenterMethod() {
        return rectGetCenterMethod;
    }

    String colorClass() {
        return colorClass;
    }

    String colorGetRed255Method() {
        return colorGetRed255Method;
    }

    String colorGetGreen255Method() {
        return colorGetGreen255Method;
    }

    String colorGetBlue255Method() {
        return colorGetBlue255Method;
    }

    String colorGetAlpha255Method() {
        return colorGetAlpha255Method;
    }

    String kotlinFunction1Class() {
        return kotlinFunction1Class;
    }

    String kotlinUnitClass() {
        return kotlinUnitClass;
    }

    String kotlinUnitInstanceField() {
        return kotlinUnitInstanceField;
    }

    String projectClass() {
        return projectClass;
    }

    String projectModelPathGetter() {
        return projectModelPathGetter;
    }

    String projectModelPathSetter() {
        return projectModelPathSetter;
    }

    String projectModelNameGetter() {
        return projectModelNameGetter;
    }

    String projectDirtyGetter() {
        return projectDirtyGetter;
    }

    String projectDirtySetter() {
        return projectDirtySetter;
    }

    String projectSaveExeMethod() {
        return projectSaveExeMethod;
    }

    String projectModelGetter() {
        return projectModelGetter;
    }

    String modelSdkClass() {
        return modelSdkClass;
    }

    String modelSdkGetCoreModelMethod() {
        return modelSdkGetCoreModelMethod;
    }

    String modelCanvasWidthGetter() {
        return modelCanvasWidthGetter;
    }

    String modelCanvasHeightGetter() {
        return modelCanvasHeightGetter;
    }

    String coreModelGetParametersMethod() {
        return coreModelGetParametersMethod;
    }

    String coreModelGetPartsMethod() {
        return coreModelGetPartsMethod;
    }

    String coreModelGetDrawablesMethod() {
        return coreModelGetDrawablesMethod;
    }

    String coreModelGetRenderOrdersMethod() {
        return coreModelGetRenderOrdersMethod;
    }

    String coreModelGetOffscreenViewsMethod() {
        return coreModelGetOffscreenViewsMethod;
    }

    String coreItemGetIdMethod() {
        return coreItemGetIdMethod;
    }

    String coreOffscreenGetRefPartIndexMethod() {
        return coreOffscreenGetRefPartIndexMethod;
    }

    String corePartGetParentPartIndexMethod() {
        return corePartGetParentPartIndexMethod;
    }

    String corePartGetOffscreenIndicesMethod() {
        return corePartGetOffscreenIndicesMethod;
    }

    String viewerMainFrameGetter() {
        return viewerMainFrameGetter;
    }

    String mainFrameSettingGetter() {
        return mainFrameSettingGetter;
    }

    String settingWidgetCurSettingGetter() {
        return settingWidgetCurSettingGetter;
    }

    String settingHolderWidgetGetter() {
        return settingHolderWidgetGetter;
    }

    String modelSettingStatisticsGetter() {
        return modelSettingStatisticsGetter;
    }

    String modelSettingStatisticsField() {
        return modelSettingStatisticsField;
    }

    String statisticsWidgetClass() {
        return statisticsWidgetClass;
    }

    String statisticsGetMethod() {
        return statisticsGetMethod;
    }

    String statisticsGetOffscreenDepthMethod() {
        return statisticsGetOffscreenDepthMethod;
    }

    String renderOrderWidgetClass() {
        return renderOrderWidgetClass;
    }

    String renderOrderGetModelViewMethod() {
        return renderOrderGetModelViewMethod;
    }

    String renderOrderGetTableDataMethod() {
        return renderOrderGetTableDataMethod;
    }

    String modelSettingClass() {
        return modelSettingClass;
    }
}
