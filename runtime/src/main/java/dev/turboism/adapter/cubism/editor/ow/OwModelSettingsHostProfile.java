package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from
 * {@code target-classes/ow-model-settings.json} via {@link CubismVersionAdapter}.
 */
final class OwModelSettingsHostProfile {

    static final String TABLE = "ow-model-settings";
    static final String GEN_V1 = "v1";
    static final String GEN_V2 = "v2";

    private static final CubismVersionAdapter<OwModelSettingsHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwModelSettingsHostProfile::new);

    private final String version;
    private final String generation;
    private final boolean textureSettingsSupported;
    private final boolean edgeColorExtensionSupported;
    private final String projectClass;
    private final String projectBaseDirGetter;
    private final String projectModelGetter;
    private final String projectAppProjectGetter;
    private final String projectDirtySetter;
    private final String appProjectClass;
    private final String appProjectPhysicsHolderGetter;
    private final String physicsHolderClass;
    private final String physicsHolderEntryGetter;
    private final String physicsEntryClass;
    private final String physicsEntryFpsGetter;
    private final String physicsEntrySettingIteratorGetter;
    private final String physicsEntryApplyMethod;
    private final String physicsEntryFileInfoGetter;
    private final String physicsFileInfoPathGetter;
    private final String physicsSettingIdGetter;
    private final String v1ProjectPhysicsGetter;
    private final String v1PhysicsClass;
    private final String v1PhysicsFilePathGetter;
    private final String v1PhysicsSetGetter;
    private final String v1PhysicsSetFpsGetter;
    private final String v1PhysicsSetSourcesGetter;
    private final String v1PhysicsSetGravityGetter;
    private final String v1PhysicsSetWindGetter;
    private final String v1PhysicsSetModelSourceGetter;
    private final String v1PhysicsSetModelSourceSetter;
    private final String v1PhysicsControllerClass;
    private final String v1PhysicsControllerStepMethod;
    private final String v1PhysicsSolverClass;
    private final String v1CopyableHelperClass;
    private final String v1CopyableCopyMethod;
    private final String v1PreviewWidgetClass;
    private final String v1PreviewWidgetPhysicsControllerField;
    private final String v1CoreModelClass;
    private final String v1ModelCoreGetter;
    private final String v1ModelSourceGetter;
    private final String v1CoreModelParameterSetGetter;
    private final String v1ModelPhysicsSettingCopyGetter;
    private final String v1ModelSetParamFloatMethod;
    private final String v1ParameterIdClass;
    private final String v1ParameterIdStringGetter;
    private final String modelBaseClass;
    private final String modelSdkClass;
    private final String modelSdkForJavaModelGetter;
    private final String modelFilePathGetter;
    private final String modelCanvasWidthGetter;
    private final String modelCanvasHeightGetter;
    private final String modelUseOldBezierGetter;
    private final String modelUseOldBezierSetter;
    private final String modelPartsGetter;
    private final String modelSetPartOpacityMethod;
    private final String modelResetPartsOpacityMethod;
    private final String modelTexturesGetter;
    private final String modelUpdateMethod;
    private final String modelUpdateMipmapMethod;
    private final String partClass;
    private final String partIdGetter;
    private final String partNameGetter;
    private final String partOpacityGetter;
    private final String partOpacitySetter;
    private final String textureClass;
    private final String textureFilePathGetter;
    private final String textureFilePathSetter;
    private final String textureGpuGetter;
    private final String gpuTextureClass;
    private final String gpuTextureBaseClass;
    private final String gpuTextureLoadMethod;
    private final String gpuTextureReinitMethod;
    private final String writableImageClass;
    private final String writableImageCompanionField;
    private final String writableImageCompanionClass;
    private final String writableImageLoadMethod;
    private final String imageResourceClass;
    private final String edgeColorHelperClass;
    private final String edgeColorHelperInstanceField;
    private final String edgeColorExtendMethod;
    private final String modelSettingClass;
    private final String partSettingWidgetClass;
    private final String textureSettingWidgetClass;

    private OwModelSettingsHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.textureSettingsSupported = Boolean.parseBoolean(facts.value("textureSettingsSupported"));
        this.edgeColorExtensionSupported = Boolean.parseBoolean(facts.value("edgeColorExtensionSupported"));
        this.projectClass = facts.value("projectClass");
        this.projectBaseDirGetter = facts.value("projectBaseDirGetter");
        this.projectModelGetter = facts.value("projectModelGetter");
        this.projectAppProjectGetter = all.get("projectAppProjectGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.appProjectClass = all.get("appProjectClass");
        this.appProjectPhysicsHolderGetter = all.get("appProjectPhysicsHolderGetter");
        this.physicsHolderClass = all.get("physicsHolderClass");
        this.physicsHolderEntryGetter = all.get("physicsHolderEntryGetter");
        this.physicsEntryClass = all.get("physicsEntryClass");
        this.physicsEntryFpsGetter = all.get("physicsEntryFpsGetter");
        this.physicsEntrySettingIteratorGetter = all.get("physicsEntrySettingIteratorGetter");
        this.physicsEntryApplyMethod = all.get("physicsEntryApplyMethod");
        this.physicsEntryFileInfoGetter = all.get("physicsEntryFileInfoGetter");
        this.physicsFileInfoPathGetter = all.get("physicsFileInfoPathGetter");
        this.physicsSettingIdGetter = all.get("physicsSettingIdGetter");
        this.v1ProjectPhysicsGetter = all.get("v1ProjectPhysicsGetter");
        this.v1PhysicsClass = all.get("v1PhysicsClass");
        this.v1PhysicsFilePathGetter = all.get("v1PhysicsFilePathGetter");
        this.v1PhysicsSetGetter = all.get("v1PhysicsSetGetter");
        this.v1PhysicsSetFpsGetter = all.get("v1PhysicsSetFpsGetter");
        this.v1PhysicsSetSourcesGetter = all.get("v1PhysicsSetSourcesGetter");
        this.v1PhysicsSetGravityGetter = all.get("v1PhysicsSetGravityGetter");
        this.v1PhysicsSetWindGetter = all.get("v1PhysicsSetWindGetter");
        this.v1PhysicsSetModelSourceGetter = all.get("v1PhysicsSetModelSourceGetter");
        this.v1PhysicsSetModelSourceSetter = all.get("v1PhysicsSetModelSourceSetter");
        this.v1PhysicsControllerClass = all.get("v1PhysicsControllerClass");
        this.v1PhysicsControllerStepMethod = all.get("v1PhysicsControllerStepMethod");
        this.v1PhysicsSolverClass = all.get("v1PhysicsSolverClass");
        this.v1CopyableHelperClass = all.get("v1CopyableHelperClass");
        this.v1CopyableCopyMethod = all.get("v1CopyableCopyMethod");
        this.v1PreviewWidgetClass = all.get("v1PreviewWidgetClass");
        this.v1PreviewWidgetPhysicsControllerField = all.get("v1PreviewWidgetPhysicsControllerField");
        this.v1CoreModelClass = all.get("v1CoreModelClass");
        this.v1ModelCoreGetter = all.get("v1ModelCoreGetter");
        this.v1ModelSourceGetter = all.get("v1ModelSourceGetter");
        this.v1CoreModelParameterSetGetter = all.get("v1CoreModelParameterSetGetter");
        this.v1ModelPhysicsSettingCopyGetter = all.get("v1ModelPhysicsSettingCopyGetter");
        this.v1ModelSetParamFloatMethod = all.get("v1ModelSetParamFloatMethod");
        this.v1ParameterIdClass = all.get("v1ParameterIdClass");
        this.v1ParameterIdStringGetter = all.get("v1ParameterIdStringGetter");
        this.modelBaseClass = facts.value("modelBaseClass");
        this.modelSdkClass = facts.value("modelSdkClass");
        this.modelSdkForJavaModelGetter = all.get("modelSdkForJavaModelGetter");
        this.modelFilePathGetter = facts.value("modelFilePathGetter");
        this.modelCanvasWidthGetter = facts.value("modelCanvasWidthGetter");
        this.modelCanvasHeightGetter = facts.value("modelCanvasHeightGetter");
        this.modelUseOldBezierGetter = facts.value("modelUseOldBezierGetter");
        this.modelUseOldBezierSetter = facts.value("modelUseOldBezierSetter");
        this.modelPartsGetter = facts.value("modelPartsGetter");
        this.modelSetPartOpacityMethod = facts.value("modelSetPartOpacityMethod");
        this.modelResetPartsOpacityMethod = facts.value("modelResetPartsOpacityMethod");
        this.modelTexturesGetter = facts.value("modelTexturesGetter");
        this.modelUpdateMethod = facts.value("modelUpdateMethod");
        this.modelUpdateMipmapMethod = facts.value("modelUpdateMipmapMethod");
        this.partClass = facts.value("partClass");
        this.partIdGetter = facts.value("partIdGetter");
        this.partNameGetter = facts.value("partNameGetter");
        this.partOpacityGetter = facts.value("partOpacityGetter");
        this.partOpacitySetter = facts.value("partOpacitySetter");
        this.textureClass = facts.value("textureClass");
        this.textureFilePathGetter = facts.value("textureFilePathGetter");
        this.textureFilePathSetter = facts.value("textureFilePathSetter");
        this.textureGpuGetter = facts.value("textureGpuGetter");
        this.gpuTextureClass = facts.value("gpuTextureClass");
        this.gpuTextureBaseClass = facts.value("gpuTextureBaseClass");
        this.gpuTextureLoadMethod = facts.value("gpuTextureLoadMethod");
        this.gpuTextureReinitMethod = facts.value("gpuTextureReinitMethod");
        this.writableImageClass = facts.value("writableImageClass");
        this.writableImageCompanionField = facts.value("writableImageCompanionField");
        this.writableImageCompanionClass = facts.value("writableImageCompanionClass");
        this.writableImageLoadMethod = facts.value("writableImageLoadMethod");
        this.imageResourceClass = facts.value("imageResourceClass");
        this.edgeColorHelperClass = all.get("edgeColorHelperClass");
        this.edgeColorHelperInstanceField = all.get("edgeColorHelperInstanceField");
        this.edgeColorExtendMethod = all.get("edgeColorExtendMethod");
        this.modelSettingClass = facts.value("modelSettingClass");
        this.partSettingWidgetClass = facts.value("partSettingWidgetClass");
        this.textureSettingWidgetClass = all.get("textureSettingWidgetClass");
        if (this.edgeColorExtensionSupported) {
            requireNonBlank("edgeColorHelperClass", this.edgeColorHelperClass);
            requireNonBlank("edgeColorHelperInstanceField", this.edgeColorHelperInstanceField);
            requireNonBlank("edgeColorExtendMethod", this.edgeColorExtendMethod);
        }
        if (GEN_V1.equals(this.generation)) {
            requireNonBlank("v1ProjectPhysicsGetter", this.v1ProjectPhysicsGetter);
            requireNonBlank("v1PhysicsClass", this.v1PhysicsClass);
            requireNonBlank("v1PhysicsFilePathGetter", this.v1PhysicsFilePathGetter);
            requireNonBlank("v1PhysicsSetGetter", this.v1PhysicsSetGetter);
            requireNonBlank("v1PhysicsSetFpsGetter", this.v1PhysicsSetFpsGetter);
            requireNonBlank("v1PhysicsSetSourcesGetter", this.v1PhysicsSetSourcesGetter);
            requireNonBlank("v1PhysicsSetGravityGetter", this.v1PhysicsSetGravityGetter);
            requireNonBlank("v1PhysicsSetWindGetter", this.v1PhysicsSetWindGetter);
            requireNonBlank("v1PhysicsSetModelSourceGetter", this.v1PhysicsSetModelSourceGetter);
            requireNonBlank("v1PhysicsSetModelSourceSetter", this.v1PhysicsSetModelSourceSetter);
            requireNonBlank("v1PhysicsControllerClass", this.v1PhysicsControllerClass);
            requireNonBlank("v1PhysicsControllerStepMethod", this.v1PhysicsControllerStepMethod);
            requireNonBlank("v1PhysicsSolverClass", this.v1PhysicsSolverClass);
            requireNonBlank("v1CopyableHelperClass", this.v1CopyableHelperClass);
            requireNonBlank("v1CopyableCopyMethod", this.v1CopyableCopyMethod);
            requireNonBlank("v1PreviewWidgetClass", this.v1PreviewWidgetClass);
            requireNonBlank("v1PreviewWidgetPhysicsControllerField", this.v1PreviewWidgetPhysicsControllerField);
            requireNonBlank("v1CoreModelClass", this.v1CoreModelClass);
            requireNonBlank("v1ModelCoreGetter", this.v1ModelCoreGetter);
            requireNonBlank("v1ModelSourceGetter", this.v1ModelSourceGetter);
            requireNonBlank("v1CoreModelParameterSetGetter", this.v1CoreModelParameterSetGetter);
            requireNonBlank("v1ModelPhysicsSettingCopyGetter", this.v1ModelPhysicsSettingCopyGetter);
            requireNonBlank("v1ModelSetParamFloatMethod", this.v1ModelSetParamFloatMethod);
            requireNonBlank("v1ParameterIdClass", this.v1ParameterIdClass);
            requireNonBlank("v1ParameterIdStringGetter", this.v1ParameterIdStringGetter);
        }
    }

    private void requireNonBlank(final String key, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "Missing required V1 OW Model Settings symbol '" + key + "' for Cubism version " + version);
        }
    }

    static Optional<OwModelSettingsHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwModelSettingsHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "OW Model Settings host profile is not reviewed for version: " + version));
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

    boolean textureSettingsSupported() {
        return textureSettingsSupported;
    }

    boolean edgeColorExtensionSupported() {
        return edgeColorExtensionSupported;
    }

    String projectClass() {
        return projectClass;
    }

    String projectBaseDirGetter() {
        return projectBaseDirGetter;
    }

    String projectModelGetter() {
        return projectModelGetter;
    }

    String projectAppProjectGetter() {
        return projectAppProjectGetter;
    }

    String projectDirtySetter() {
        return projectDirtySetter;
    }

    String appProjectClass() {
        return appProjectClass;
    }

    String appProjectPhysicsHolderGetter() {
        return appProjectPhysicsHolderGetter;
    }

    String physicsHolderClass() {
        return physicsHolderClass;
    }

    String physicsHolderEntryGetter() {
        return physicsHolderEntryGetter;
    }

    String physicsEntryClass() {
        return physicsEntryClass;
    }

    String physicsEntryFpsGetter() {
        return physicsEntryFpsGetter;
    }

    String physicsEntrySettingIteratorGetter() {
        return physicsEntrySettingIteratorGetter;
    }

    String physicsEntryApplyMethod() {
        return physicsEntryApplyMethod;
    }

    String physicsEntryFileInfoGetter() {
        return physicsEntryFileInfoGetter;
    }

    String physicsFileInfoPathGetter() {
        return physicsFileInfoPathGetter;
    }

    String physicsSettingIdGetter() {
        return physicsSettingIdGetter;
    }

    String v1ProjectPhysicsGetter() {
        return v1ProjectPhysicsGetter;
    }

    String v1PhysicsClass() {
        return v1PhysicsClass;
    }

    String v1PhysicsFilePathGetter() {
        return v1PhysicsFilePathGetter;
    }

    String v1PhysicsSetGetter() {
        return v1PhysicsSetGetter;
    }

    String v1PhysicsSetFpsGetter() {
        return v1PhysicsSetFpsGetter;
    }

    String v1PhysicsSetSourcesGetter() {
        return v1PhysicsSetSourcesGetter;
    }

    String v1PhysicsSetGravityGetter() {
        return v1PhysicsSetGravityGetter;
    }

    String v1PhysicsSetWindGetter() {
        return v1PhysicsSetWindGetter;
    }

    String v1PhysicsSetModelSourceGetter() {
        return v1PhysicsSetModelSourceGetter;
    }

    String v1PhysicsSetModelSourceSetter() {
        return v1PhysicsSetModelSourceSetter;
    }

    String v1PhysicsControllerClass() {
        return v1PhysicsControllerClass;
    }

    String v1PhysicsControllerStepMethod() {
        return v1PhysicsControllerStepMethod;
    }

    String v1PhysicsSolverClass() {
        return v1PhysicsSolverClass;
    }

    String v1CopyableHelperClass() {
        return v1CopyableHelperClass;
    }

    String v1CopyableCopyMethod() {
        return v1CopyableCopyMethod;
    }

    String v1PreviewWidgetClass() {
        return v1PreviewWidgetClass;
    }

    String v1PreviewWidgetPhysicsControllerField() {
        return v1PreviewWidgetPhysicsControllerField;
    }

    String v1CoreModelClass() {
        return v1CoreModelClass;
    }

    String v1ModelCoreGetter() {
        return v1ModelCoreGetter;
    }

    String v1ModelSourceGetter() {
        return v1ModelSourceGetter;
    }

    String v1CoreModelParameterSetGetter() {
        return v1CoreModelParameterSetGetter;
    }

    String v1ModelPhysicsSettingCopyGetter() {
        return v1ModelPhysicsSettingCopyGetter;
    }

    String v1ModelSetParamFloatMethod() {
        return v1ModelSetParamFloatMethod;
    }

    String v1ParameterIdClass() {
        return v1ParameterIdClass;
    }

    String v1ParameterIdStringGetter() {
        return v1ParameterIdStringGetter;
    }

    String modelBaseClass() {
        return modelBaseClass;
    }

    String modelSdkClass() {
        return modelSdkClass;
    }

    String modelSdkForJavaModelGetter() {
        return modelSdkForJavaModelGetter;
    }

    String modelFilePathGetter() {
        return modelFilePathGetter;
    }

    String modelCanvasWidthGetter() {
        return modelCanvasWidthGetter;
    }

    String modelCanvasHeightGetter() {
        return modelCanvasHeightGetter;
    }

    String modelUseOldBezierGetter() {
        return modelUseOldBezierGetter;
    }

    String modelUseOldBezierSetter() {
        return modelUseOldBezierSetter;
    }

    String modelPartsGetter() {
        return modelPartsGetter;
    }

    String modelSetPartOpacityMethod() {
        return modelSetPartOpacityMethod;
    }

    String modelResetPartsOpacityMethod() {
        return modelResetPartsOpacityMethod;
    }

    String modelTexturesGetter() {
        return modelTexturesGetter;
    }

    String modelUpdateMethod() {
        return modelUpdateMethod;
    }

    String modelUpdateMipmapMethod() {
        return modelUpdateMipmapMethod;
    }

    String partClass() {
        return partClass;
    }

    String partIdGetter() {
        return partIdGetter;
    }

    String partNameGetter() {
        return partNameGetter;
    }

    String partOpacityGetter() {
        return partOpacityGetter;
    }

    String partOpacitySetter() {
        return partOpacitySetter;
    }

    String textureClass() {
        return textureClass;
    }

    String textureFilePathGetter() {
        return textureFilePathGetter;
    }

    String textureFilePathSetter() {
        return textureFilePathSetter;
    }

    String textureGpuGetter() {
        return textureGpuGetter;
    }

    String gpuTextureClass() {
        return gpuTextureClass;
    }

    String gpuTextureBaseClass() {
        return gpuTextureBaseClass;
    }

    String gpuTextureLoadMethod() {
        return gpuTextureLoadMethod;
    }

    String gpuTextureReinitMethod() {
        return gpuTextureReinitMethod;
    }

    String writableImageClass() {
        return writableImageClass;
    }

    String writableImageCompanionField() {
        return writableImageCompanionField;
    }

    String writableImageCompanionClass() {
        return writableImageCompanionClass;
    }

    String writableImageLoadMethod() {
        return writableImageLoadMethod;
    }

    String imageResourceClass() {
        return imageResourceClass;
    }

    String edgeColorHelperClass() {
        return edgeColorHelperClass;
    }

    String edgeColorHelperInstanceField() {
        return edgeColorHelperInstanceField;
    }

    String edgeColorExtendMethod() {
        return edgeColorExtendMethod;
    }

    String modelSettingClass() {
        return modelSettingClass;
    }

    String partSettingWidgetClass() {
        return partSettingWidgetClass;
    }

    String textureSettingWidgetClass() {
        return textureSettingWidgetClass;
    }
}
