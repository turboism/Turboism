package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.ReviewedResourceTable;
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
    private final String projectClass;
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
    private final String modelSettingClass;
    private final String partSettingWidgetClass;
    private final String textureSettingWidgetClass;

    private OwModelSettingsHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.textureSettingsSupported = Boolean.parseBoolean(facts.value("textureSettingsSupported"));
        this.projectClass = facts.value("projectClass");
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
        this.modelSettingClass = facts.value("modelSettingClass");
        this.partSettingWidgetClass = facts.value("partSettingWidgetClass");
        this.textureSettingWidgetClass = all.get("textureSettingWidgetClass");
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

    String projectClass() {
        return projectClass;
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
