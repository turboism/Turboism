package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from {@code target-classes/ow-expression-pose.json}
 * via {@link CubismVersionAdapter} and {@link dev.turboism.mapping.verification.contract.ReviewedResourceTable}.
 *
 * <p>No obfuscated Cubism class, field, or method names are hardcoded in Java; every cross-version
 * difference across all 21 reviewed Cubism releases is externalized in the v2 host table.</p>
 */
final class OwExpressionPoseHostProfile {

    static final String TABLE = "ow-expression-pose";
    static final String GEN_V1 = "v1";
    static final String GEN_V2 = "v2";
    static final String PREVIEW_WIDGET_V1 = "widgetV1";
    static final String PREVIEW_WIDGET_V2 = "widgetV2";
    static final String PREVIEW_CONTROLLER_V2 = "controllerV2";

    private static final CubismVersionAdapter<OwExpressionPoseHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwExpressionPoseHostProfile::reviewed);

    private final String version;
    private final String generation;
    private final String previewExpressionMode;
    private final String dropFrameClass;
    private final String dropFrameCompanionClass;
    private final String dropFrameCompanionField;
    private final String dropFrameInstanceGetter;
    private final String dropFrameSingletonGetter;
    private final String dropFrameMainFrameGetter;
    private final String dropFrameUiModelListGetter;
    private final String dropFrameOpenModel3JsonMethod;
    private final String dropFrameExitMethod;
    private final String viewerClass;
    private final String viewerUiModelGetter;
    private final String viewerMainFrameGetter;
    private final String viewerShowMethod;
    private final String viewerDisposeMethod;
    private final String mainFramePreviewGetter;
    private final String mainFrameCFrameGetter;
    private final String cFrameSwingGetter;
    private final String uiModelClass;
    private final String uiModelViewerGetter;
    private final String uiModelProjectGetter;
    private final String uiModelPreviewControllerGetter;
    private final String previewControllerClass;
    private final String previewControllerSetExpr;
    private final String previewWidgetClass;
    private final String previewWidgetSetExpr;
    private final String projectClass;
    private final String projectModelPathGetter;
    private final String projectModelPathSetter;
    private final String projectDirtyGetter;
    private final String projectDirtySetter;
    private final String projectSaveExeMethod;
    private final String projectSaveAsMethod;
    private final String projectAppProjectGetter;
    private final String appProjectClass;
    private final String appProjectExprListGetter;
    private final String appProjectExprEntryClass;
    private final String exprEntryGetter;
    private final String appProjectPoseHolderGetter;
    private final String appProjectPoseHolderClass;
    private final String poseHolderEntryGetter;
    private final String exprCreateMethod;
    private final String exprImportMethod;
    private final String exprDeleteMethod;
    private final String exprSetNameMethod;
    private final String exprInitMethod;
    private final String exprSetupMethod;
    private final String poseCreateMethod;
    private final String poseImportMethod;
    private final String poseDeleteMethod;
    private final String poseSetMethod;
    private final String poseInitMethod;
    private final String poseSetupMethod;
    private final String assetIoProviderClass;
    private final String assetIoProviderField;
    private final String assetIoReaderMethod;
    private final String exprClass;
    private final String exprNameGetter;
    private final String exprFileGetter;
    private final String exprFadeInGetter;
    private final String exprFadeInSetter;
    private final String exprFadeOutGetter;
    private final String exprFadeOutSetter;
    private final String exprDirtyGetter;
    private final String exprSaveMethod;
    private final String exprSaveToMethod;
    private final String exprIncludeParamMethod;
    private final String exprExcludeParamMethod;
    private final String exprIsIncludedParamMethod;
    private final String exprBlendTypeGetter;
    private final String exprBlendTypeSetter;
    private final String exprTargetValueGetter;
    private final String exprTargetValueSetter;
    private final String exprSdkWrapperGetter;
    private final String exprSdkWrapperClass;
    private final String sdkWrapperParamsGetter;
    private final String sdkWrapperParamClass;
    private final String exprParamIdGetter;
    private final String exprParamBlendGetter;
    private final String exprParamBlendSetter;
    private final String exprParamValueGetter;
    private final String exprParamValueSetter;
    private final String blendEnumClass;
    private final String blendAddName;
    private final String blendMultiplyName;
    private final String blendOverwriteName;
    private final String exprWidgetClass;
    private final String poseClass;
    private final String poseFileGetter;
    private final String poseFadeInGetter;
    private final String poseFadeInSetter;
    private final String poseDirtyGetter;
    private final String poseEnableGetter;
    private final String poseEnableSetter;
    private final String poseRowsGetter;
    private final String poseSyncMethod;
    private final String poseSaveMethod;
    private final String poseSaveToMethod;
    private final String poseRowClass;
    private final String poseRowPartIdGetter;
    private final String poseRowGroupGetter;
    private final String poseRowGroupSetter;
    private final String poseRowLinkGetter;
    private final String poseRowLinkSetter;
    private final String poseWidgetClass;
    private final String poseFadeSliderGetter;
    private final String poseTableModelClass;

    private OwExpressionPoseHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> allValues = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.previewExpressionMode = facts.value("previewExpressionMode");
        this.dropFrameClass = facts.value("dropFrameClass");
        this.dropFrameCompanionClass = facts.value("dropFrameCompanionClass");
        this.dropFrameCompanionField = facts.value("dropFrameCompanionField");
        this.dropFrameInstanceGetter = facts.value("dropFrameInstanceGetter");
        this.dropFrameSingletonGetter = facts.value("dropFrameSingletonGetter");
        this.dropFrameMainFrameGetter = facts.value("dropFrameMainFrameGetter");
        this.dropFrameUiModelListGetter = facts.value("dropFrameUiModelListGetter");
        this.dropFrameOpenModel3JsonMethod = facts.value("dropFrameOpenModel3JsonMethod");
        this.dropFrameExitMethod = facts.value("dropFrameExitMethod");
        this.viewerClass = facts.value("viewerClass");
        this.viewerUiModelGetter = facts.value("viewerUiModelGetter");
        this.viewerMainFrameGetter = facts.value("viewerMainFrameGetter");
        this.viewerShowMethod = facts.value("viewerShowMethod");
        this.viewerDisposeMethod = facts.value("viewerDisposeMethod");
        this.mainFramePreviewGetter = facts.value("mainFramePreviewGetter");
        this.mainFrameCFrameGetter = facts.value("mainFrameCFrameGetter");
        this.cFrameSwingGetter = facts.value("cFrameSwingGetter");
        this.uiModelClass = facts.value("uiModelClass");
        this.uiModelViewerGetter = facts.value("uiModelViewerGetter");
        this.uiModelProjectGetter = facts.value("uiModelProjectGetter");
        this.uiModelPreviewControllerGetter = allValues.get("uiModelPreviewControllerGetter");
        this.previewControllerClass = allValues.get("previewControllerClass");
        this.previewControllerSetExpr = allValues.get("previewControllerSetExpr");
        this.previewWidgetClass = facts.value("previewWidgetClass");
        this.previewWidgetSetExpr = facts.value("previewWidgetSetExpr");
        this.projectClass = facts.value("projectClass");
        this.projectModelPathGetter = facts.value("projectModelPathGetter");
        this.projectModelPathSetter = facts.value("projectModelPathSetter");
        this.projectDirtyGetter = facts.value("projectDirtyGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.projectSaveExeMethod = facts.value("projectSaveExeMethod");
        this.projectSaveAsMethod = facts.value("projectSaveAsMethod");
        this.projectAppProjectGetter = allValues.get("projectAppProjectGetter");
        this.appProjectClass = allValues.get("appProjectClass");
        this.appProjectExprListGetter = facts.value("appProjectExprListGetter");
        this.appProjectExprEntryClass = allValues.get("appProjectExprEntryClass");
        this.exprEntryGetter = allValues.get("exprEntryGetter");
        this.appProjectPoseHolderGetter = facts.value("appProjectPoseHolderGetter");
        this.appProjectPoseHolderClass = allValues.get("appProjectPoseHolderClass");
        this.poseHolderEntryGetter = allValues.get("poseHolderEntryGetter");
        this.exprCreateMethod = allValues.get("exprCreateMethod");
        this.exprImportMethod = facts.value("exprImportMethod");
        this.exprDeleteMethod = facts.value("exprDeleteMethod");
        this.exprSetNameMethod = allValues.get("exprSetNameMethod");
        this.exprInitMethod = allValues.get("exprInitMethod");
        this.exprSetupMethod = allValues.get("exprSetupMethod");
        this.poseCreateMethod = allValues.get("poseCreateMethod");
        this.poseImportMethod = facts.value("poseImportMethod");
        this.poseDeleteMethod = facts.value("poseDeleteMethod");
        this.poseSetMethod = allValues.get("poseSetMethod");
        this.poseInitMethod = allValues.get("poseInitMethod");
        this.poseSetupMethod = allValues.get("poseSetupMethod");
        this.assetIoProviderClass = allValues.get("assetIoProviderClass");
        this.assetIoProviderField = allValues.get("assetIoProviderField");
        this.assetIoReaderMethod = allValues.get("assetIoReaderMethod");
        this.exprClass = facts.value("exprClass");
        this.exprNameGetter = facts.value("exprNameGetter");
        this.exprFileGetter = facts.value("exprFileGetter");
        this.exprFadeInGetter = facts.value("exprFadeInGetter");
        this.exprFadeInSetter = facts.value("exprFadeInSetter");
        this.exprFadeOutGetter = facts.value("exprFadeOutGetter");
        this.exprFadeOutSetter = facts.value("exprFadeOutSetter");
        this.exprDirtyGetter = facts.value("exprDirtyGetter");
        this.exprSaveMethod = facts.value("exprSaveMethod");
        this.exprSaveToMethod = facts.value("exprSaveToMethod");
        this.exprIncludeParamMethod = facts.value("exprIncludeParamMethod");
        this.exprExcludeParamMethod = facts.value("exprExcludeParamMethod");
        this.exprIsIncludedParamMethod = allValues.get("exprIsIncludedParamMethod");
        this.exprBlendTypeGetter = allValues.get("exprBlendTypeGetter");
        this.exprBlendTypeSetter = allValues.get("exprBlendTypeSetter");
        this.exprTargetValueGetter = allValues.get("exprTargetValueGetter");
        this.exprTargetValueSetter = allValues.get("exprTargetValueSetter");
        this.exprSdkWrapperGetter = allValues.get("exprSdkWrapperGetter");
        this.exprSdkWrapperClass = allValues.get("exprSdkWrapperClass");
        this.sdkWrapperParamsGetter = allValues.get("sdkWrapperParamsGetter");
        this.sdkWrapperParamClass = facts.value("sdkWrapperParamClass");
        this.exprParamIdGetter = facts.value("exprParamIdGetter");
        this.exprParamBlendGetter = facts.value("exprParamBlendGetter");
        this.exprParamBlendSetter = facts.value("exprParamBlendSetter");
        this.exprParamValueGetter = facts.value("exprParamValueGetter");
        this.exprParamValueSetter = facts.value("exprParamValueSetter");
        this.blendEnumClass = facts.value("blendEnumClass");
        this.blendAddName = facts.value("blendAddName");
        this.blendMultiplyName = facts.value("blendMultiplyName");
        this.blendOverwriteName = facts.value("blendOverwriteName");
        this.exprWidgetClass = facts.value("exprWidgetClass");
        this.poseClass = facts.value("poseClass");
        this.poseFileGetter = facts.value("poseFileGetter");
        this.poseFadeInGetter = facts.value("poseFadeInGetter");
        this.poseFadeInSetter = facts.value("poseFadeInSetter");
        this.poseDirtyGetter = facts.value("poseDirtyGetter");
        this.poseEnableGetter = allValues.get("poseEnableGetter");
        this.poseEnableSetter = allValues.get("poseEnableSetter");
        this.poseRowsGetter = facts.value("poseRowsGetter");
        this.poseSyncMethod = facts.value("poseSyncMethod");
        this.poseSaveMethod = facts.value("poseSaveMethod");
        this.poseSaveToMethod = facts.value("poseSaveToMethod");
        this.poseRowClass = facts.value("poseRowClass");
        this.poseRowPartIdGetter = facts.value("poseRowPartIdGetter");
        this.poseRowGroupGetter = facts.value("poseRowGroupGetter");
        this.poseRowGroupSetter = facts.value("poseRowGroupSetter");
        this.poseRowLinkGetter = facts.value("poseRowLinkGetter");
        this.poseRowLinkSetter = facts.value("poseRowLinkSetter");
        this.poseWidgetClass = facts.value("poseWidgetClass");
        this.poseFadeSliderGetter = facts.value("poseFadeSliderGetter");
        this.poseTableModelClass = facts.value("poseTableModelClass");
    }

    private static OwExpressionPoseHostProfile reviewed(final CubismVersionAdapter.VersionFacts facts) {
        return new OwExpressionPoseHostProfile(facts);
    }

    static Optional<OwExpressionPoseHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwExpressionPoseHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "Native Expression & Pose host profile is not reviewed for version: " + version));
    }

    static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    String version() {
        return version;
    }

    boolean isV1() {
        return GEN_V1.equals(generation);
    }

    boolean isV2() {
        return GEN_V2.equals(generation);
    }

    String generation() {
        return generation;
    }

    String previewExpressionMode() {
        return previewExpressionMode;
    }

    String dropFrameClass() {
        return dropFrameClass;
    }

    String dropFrameCompanionClass() {
        return dropFrameCompanionClass;
    }

    String dropFrameCompanionField() {
        return dropFrameCompanionField;
    }

    String dropFrameInstanceGetter() {
        return dropFrameInstanceGetter;
    }

    String dropFrameSingletonGetter() {
        return dropFrameSingletonGetter;
    }

    String dropFrameMainFrameGetter() {
        return dropFrameMainFrameGetter;
    }

    String dropFrameUiModelListGetter() {
        return dropFrameUiModelListGetter;
    }

    String dropFrameOpenModel3JsonMethod() {
        return dropFrameOpenModel3JsonMethod;
    }

    String dropFrameExitMethod() {
        return dropFrameExitMethod;
    }

    String viewerClass() {
        return viewerClass;
    }

    String viewerUiModelGetter() {
        return viewerUiModelGetter;
    }

    String viewerMainFrameGetter() {
        return viewerMainFrameGetter;
    }

    String viewerShowMethod() {
        return viewerShowMethod;
    }

    String viewerDisposeMethod() {
        return viewerDisposeMethod;
    }

    String mainFramePreviewGetter() {
        return mainFramePreviewGetter;
    }

    String mainFrameCFrameGetter() {
        return mainFrameCFrameGetter;
    }

    String cFrameSwingGetter() {
        return cFrameSwingGetter;
    }

    String uiModelClass() {
        return uiModelClass;
    }

    String uiModelViewerGetter() {
        return uiModelViewerGetter;
    }

    String uiModelProjectGetter() {
        return uiModelProjectGetter;
    }

    String uiModelPreviewControllerGetter() {
        return uiModelPreviewControllerGetter;
    }

    String previewControllerClass() {
        return previewControllerClass;
    }

    String previewControllerSetExpr() {
        return previewControllerSetExpr;
    }

    String previewWidgetClass() {
        return previewWidgetClass;
    }

    String previewWidgetSetExpr() {
        return previewWidgetSetExpr;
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

    String projectDirtyGetter() {
        return projectDirtyGetter;
    }

    String projectDirtySetter() {
        return projectDirtySetter;
    }

    String projectSaveExeMethod() {
        return projectSaveExeMethod;
    }

    String projectSaveAsMethod() {
        return projectSaveAsMethod;
    }

    String projectAppProjectGetter() {
        return projectAppProjectGetter;
    }

    String appProjectClass() {
        return appProjectClass;
    }

    String appProjectExprListGetter() {
        return appProjectExprListGetter;
    }

    String appProjectExprEntryClass() {
        return appProjectExprEntryClass;
    }

    String exprEntryGetter() {
        return exprEntryGetter;
    }

    String appProjectPoseHolderGetter() {
        return appProjectPoseHolderGetter;
    }

    String appProjectPoseHolderClass() {
        return appProjectPoseHolderClass;
    }

    String poseHolderEntryGetter() {
        return poseHolderEntryGetter;
    }

    String exprCreateMethod() {
        return exprCreateMethod;
    }

    String exprImportMethod() {
        return exprImportMethod;
    }

    String exprDeleteMethod() {
        return exprDeleteMethod;
    }

    String exprSetNameMethod() {
        return exprSetNameMethod;
    }

    String exprInitMethod() {
        return exprInitMethod;
    }

    String exprSetupMethod() {
        return exprSetupMethod;
    }

    String poseCreateMethod() {
        return poseCreateMethod;
    }

    String poseImportMethod() {
        return poseImportMethod;
    }

    String poseDeleteMethod() {
        return poseDeleteMethod;
    }

    String poseSetMethod() {
        return poseSetMethod;
    }

    String poseInitMethod() {
        return poseInitMethod;
    }

    String poseSetupMethod() {
        return poseSetupMethod;
    }

    String assetIoProviderClass() {
        return assetIoProviderClass;
    }

    String assetIoProviderField() {
        return assetIoProviderField;
    }

    String assetIoReaderMethod() {
        return assetIoReaderMethod;
    }

    String exprClass() {
        return exprClass;
    }

    String exprNameGetter() {
        return exprNameGetter;
    }

    String exprFileGetter() {
        return exprFileGetter;
    }

    String exprFadeInGetter() {
        return exprFadeInGetter;
    }

    String exprFadeInSetter() {
        return exprFadeInSetter;
    }

    String exprFadeOutGetter() {
        return exprFadeOutGetter;
    }

    String exprFadeOutSetter() {
        return exprFadeOutSetter;
    }

    String exprDirtyGetter() {
        return exprDirtyGetter;
    }

    String exprSaveMethod() {
        return exprSaveMethod;
    }

    String exprSaveToMethod() {
        return exprSaveToMethod;
    }

    String exprIncludeParamMethod() {
        return exprIncludeParamMethod;
    }

    String exprExcludeParamMethod() {
        return exprExcludeParamMethod;
    }

    String exprIsIncludedParamMethod() {
        return exprIsIncludedParamMethod;
    }

    String exprBlendTypeGetter() {
        return exprBlendTypeGetter;
    }

    String exprBlendTypeSetter() {
        return exprBlendTypeSetter;
    }

    String exprTargetValueGetter() {
        return exprTargetValueGetter;
    }

    String exprTargetValueSetter() {
        return exprTargetValueSetter;
    }

    String exprSdkWrapperGetter() {
        return exprSdkWrapperGetter;
    }

    String exprSdkWrapperClass() {
        return exprSdkWrapperClass;
    }

    String sdkWrapperParamsGetter() {
        return sdkWrapperParamsGetter;
    }

    String sdkWrapperParamClass() {
        return sdkWrapperParamClass;
    }

    String exprParamIdGetter() {
        return exprParamIdGetter;
    }

    String exprParamBlendGetter() {
        return exprParamBlendGetter;
    }

    String exprParamBlendSetter() {
        return exprParamBlendSetter;
    }

    String exprParamValueGetter() {
        return exprParamValueGetter;
    }

    String exprParamValueSetter() {
        return exprParamValueSetter;
    }

    String blendEnumClass() {
        return blendEnumClass;
    }

    String blendAddName() {
        return blendAddName;
    }

    String blendMultiplyName() {
        return blendMultiplyName;
    }

    String blendOverwriteName() {
        return blendOverwriteName;
    }

    String exprWidgetClass() {
        return exprWidgetClass;
    }

    String poseClass() {
        return poseClass;
    }

    String poseFileGetter() {
        return poseFileGetter;
    }

    String poseFadeInGetter() {
        return poseFadeInGetter;
    }

    String poseFadeInSetter() {
        return poseFadeInSetter;
    }

    String poseDirtyGetter() {
        return poseDirtyGetter;
    }

    String poseEnableGetter() {
        return poseEnableGetter;
    }

    String poseEnableSetter() {
        return poseEnableSetter;
    }

    String poseRowsGetter() {
        return poseRowsGetter;
    }

    String poseSyncMethod() {
        return poseSyncMethod;
    }

    String poseSaveMethod() {
        return poseSaveMethod;
    }

    String poseSaveToMethod() {
        return poseSaveToMethod;
    }

    String poseRowClass() {
        return poseRowClass;
    }

    String poseRowPartIdGetter() {
        return poseRowPartIdGetter;
    }

    String poseRowGroupGetter() {
        return poseRowGroupGetter;
    }

    String poseRowGroupSetter() {
        return poseRowGroupSetter;
    }

    String poseRowLinkGetter() {
        return poseRowLinkGetter;
    }

    String poseRowLinkSetter() {
        return poseRowLinkSetter;
    }

    String poseWidgetClass() {
        return poseWidgetClass;
    }

    String poseFadeSliderGetter() {
        return poseFadeSliderGetter;
    }

    String poseTableModelClass() {
        return poseTableModelClass;
    }
}
