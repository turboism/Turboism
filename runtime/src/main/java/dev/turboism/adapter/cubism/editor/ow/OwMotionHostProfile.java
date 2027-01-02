package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from {@code target-classes/ow-motion.json}
 * via {@link CubismVersionAdapter}.
 */
final class OwMotionHostProfile {

    static final String TABLE = "ow-motion";
    static final String GEN_V1 = "v1";
    static final String GEN_V2 = "v2";

    private static final CubismVersionAdapter<OwMotionHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwMotionHostProfile::new);

    private final String version;
    private final String generation;
    private final String projectClass;
    private final String projectAppProjectGetter;
    private final String projectDirtySetter;
    private final String appProjectClass;
    private final String appProjectMotionStoreGetter;
    private final String appProjectImportMotionMethod;
    private final String appProjectDeleteMotionMethod;
    private final String appProjectMotionGroupNameMethod;
    private final String appProjectListMotionsMethod;
    private final String motionTreeClass;
    private final String motionEntryClass;
    private final String motionEntrySdkWrapperGetter;
    private final String motionEntryFileInfoGetter;
    private final String motionEntrySettingGetter;
    private final String motionEntryFileGetter;
    private final String motionEntryDurationGetter;
    private final String motionEntryLoopGetter;
    private final String motionEntryLoopSetter;
    private final String motionEntryFadeInLoopGetter;
    private final String motionEntryFadeInLoopSetter;
    private final String motionEntryEventsGetter;
    private final String motionEntryFadeInOriginalGetter;
    private final String motionEntryFadeOutOriginalGetter;
    private final String motionEntrySetFadeInOverrideMethod;
    private final String motionEntrySetFadeOutOverrideMethod;
    private final String motionEntryClearFadeInOverrideMethod;
    private final String motionEntryClearFadeOutOverrideMethod;
    private final String motionEntryBindSoundMethod;
    private final String motionFileInfoClass;
    private final String motionFileInfoPathGetter;
    private final String motionFileInfoNameGetter;
    private final String motionSettingClass;
    private final String motionSettingFadeInOverrideMsGetter;
    private final String motionSettingFadeOutOverrideMsGetter;
    private final String motionSettingSoundPathGetter;
    private final String motionSettingSoundPathSetter;
    private final String motionSettingSoundFileGetter;
    private final String motionStoreClass;
    private final String motionStoreGroupsGetter;
    private final String motionStoreAllMotionsGetter;
    private final String motionStoreGroupOfMotionMethod;
    private final String motionStoreAssignGroupMethod;
    private final String motionGroupClass;
    private final String motionGroupNameGetter;
    private final String motionGroupMotionsGetter;
    private final String previewControllerClass;
    private final String previewControllerMotionManagerGetter;
    private final String previewControllerStartMotionMethod;
    private final String motionManagerClass;
    private final String motionManagerIsFinishedMethod;
    private final String motionManagerStopMethod;
    private final String motionManagerStopSoundMethod;
    private final String motionSdkWrapperClass;
    private final String previewWidgetClass;
    private final String previewWidgetHintBoardGetter;
    private final String previewWidgetStartMotionMethod;
    private final String previewWidgetMotionManagerGetter;
    private final String hintBoardClass;
    private final String hintBoardEntityGetter;
    private final String eventMessageClass;
    private final String eventMessageAddTimeGetter;
    private final String v1ProjectMotionsGetter;
    private final String v1ProjectAddMotionsMethod;
    private final String v1MotionBaseClass;
    private final String v1MotionClass;
    private final String v1MotionFilePathGetter;
    private final String v1MotionFilePathSetter;
    private final String v1MotionNameGetter;
    private final String v1MotionGroupGetter;
    private final String v1MotionGroupSetter;
    private final String v1MotionDurationMsGetter;
    private final String v1MotionLoopGetter;
    private final String v1MotionLoopSetter;
    private final String v1MotionFadeInLoopGetter;
    private final String v1MotionFadeInLoopSetter;
    private final String v1MotionFadeInOrigGetter;
    private final String v1MotionFadeOutOrigGetter;
    private final String v1MotionFadeInRewriteGetter;
    private final String v1MotionFadeOutRewriteGetter;
    private final String v1MotionFadeInRewriteSetter;
    private final String v1MotionFadeOutRewriteSetter;
    private final String v1MotionSoundPathGetter;
    private final String v1MotionSetSoundFileMethod;
    private final String v1MotionRemoveSoundFileMethod;
    private final String v1MotionInitMethod;
    private final String v1MotionSetupMethod;
    private final String v1MotionManagerClass;
    private final String v1MotionManagerStopMethod;

    private OwMotionHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.projectClass = facts.value("projectClass");
        this.projectAppProjectGetter = all.get("projectAppProjectGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.appProjectClass = all.get("appProjectClass");
        this.appProjectMotionStoreGetter = all.get("appProjectMotionStoreGetter");
        this.appProjectImportMotionMethod = all.get("appProjectImportMotionMethod");
        this.appProjectDeleteMotionMethod = all.get("appProjectDeleteMotionMethod");
        this.appProjectMotionGroupNameMethod = all.get("appProjectMotionGroupNameMethod");
        this.appProjectListMotionsMethod = all.get("appProjectListMotionsMethod");
        this.motionTreeClass = all.get("motionTreeClass");
        this.motionEntryClass = all.get("motionEntryClass");
        this.motionEntrySdkWrapperGetter = all.get("motionEntrySdkWrapperGetter");
        this.motionEntryFileInfoGetter = all.get("motionEntryFileInfoGetter");
        this.motionEntrySettingGetter = all.get("motionEntrySettingGetter");
        this.motionEntryFileGetter = all.get("motionEntryFileGetter");
        this.motionEntryDurationGetter = all.get("motionEntryDurationGetter");
        this.motionEntryLoopGetter = all.get("motionEntryLoopGetter");
        this.motionEntryLoopSetter = all.get("motionEntryLoopSetter");
        this.motionEntryFadeInLoopGetter = all.get("motionEntryFadeInLoopGetter");
        this.motionEntryFadeInLoopSetter = all.get("motionEntryFadeInLoopSetter");
        this.motionEntryEventsGetter = all.get("motionEntryEventsGetter");
        this.motionEntryFadeInOriginalGetter = all.get("motionEntryFadeInOriginalGetter");
        this.motionEntryFadeOutOriginalGetter = all.get("motionEntryFadeOutOriginalGetter");
        this.motionEntrySetFadeInOverrideMethod = all.get("motionEntrySetFadeInOverrideMethod");
        this.motionEntrySetFadeOutOverrideMethod = all.get("motionEntrySetFadeOutOverrideMethod");
        this.motionEntryClearFadeInOverrideMethod = all.get("motionEntryClearFadeInOverrideMethod");
        this.motionEntryClearFadeOutOverrideMethod = all.get("motionEntryClearFadeOutOverrideMethod");
        this.motionEntryBindSoundMethod = all.get("motionEntryBindSoundMethod");
        this.motionFileInfoClass = all.get("motionFileInfoClass");
        this.motionFileInfoPathGetter = all.get("motionFileInfoPathGetter");
        this.motionFileInfoNameGetter = all.get("motionFileInfoNameGetter");
        this.motionSettingClass = all.get("motionSettingClass");
        this.motionSettingFadeInOverrideMsGetter = all.get("motionSettingFadeInOverrideMsGetter");
        this.motionSettingFadeOutOverrideMsGetter = all.get("motionSettingFadeOutOverrideMsGetter");
        this.motionSettingSoundPathGetter = all.get("motionSettingSoundPathGetter");
        this.motionSettingSoundPathSetter = all.get("motionSettingSoundPathSetter");
        this.motionSettingSoundFileGetter = all.get("motionSettingSoundFileGetter");
        this.motionStoreClass = all.get("motionStoreClass");
        this.motionStoreGroupsGetter = all.get("motionStoreGroupsGetter");
        this.motionStoreAllMotionsGetter = all.get("motionStoreAllMotionsGetter");
        this.motionStoreGroupOfMotionMethod = all.get("motionStoreGroupOfMotionMethod");
        this.motionStoreAssignGroupMethod = all.get("motionStoreAssignGroupMethod");
        this.motionGroupClass = all.get("motionGroupClass");
        this.motionGroupNameGetter = all.get("motionGroupNameGetter");
        this.motionGroupMotionsGetter = all.get("motionGroupMotionsGetter");
        this.previewControllerClass = all.get("previewControllerClass");
        this.previewControllerMotionManagerGetter = all.get("previewControllerMotionManagerGetter");
        this.previewControllerStartMotionMethod = all.get("previewControllerStartMotionMethod");
        this.motionManagerClass = all.get("motionManagerClass");
        this.motionManagerIsFinishedMethod = all.get("motionManagerIsFinishedMethod");
        this.motionManagerStopMethod = all.get("motionManagerStopMethod");
        this.motionManagerStopSoundMethod = all.get("motionManagerStopSoundMethod");
        this.motionSdkWrapperClass = all.get("motionSdkWrapperClass");
        this.previewWidgetClass = facts.value("previewWidgetClass");
        this.previewWidgetHintBoardGetter = all.get("previewWidgetHintBoardGetter");
        this.previewWidgetStartMotionMethod = all.get("previewWidgetStartMotionMethod");
        this.previewWidgetMotionManagerGetter = all.get("previewWidgetMotionManagerGetter");
        this.hintBoardClass = all.get("hintBoardClass");
        this.hintBoardEntityGetter = all.get("hintBoardEntityGetter");
        this.eventMessageClass = facts.value("eventMessageClass");
        this.eventMessageAddTimeGetter = facts.value("eventMessageAddTimeGetter");
        this.v1ProjectMotionsGetter = all.get("v1ProjectMotionsGetter");
        this.v1ProjectAddMotionsMethod = all.get("v1ProjectAddMotionsMethod");
        this.v1MotionBaseClass = all.get("v1MotionBaseClass");
        this.v1MotionClass = all.get("v1MotionClass");
        this.v1MotionFilePathGetter = all.get("v1MotionFilePathGetter");
        this.v1MotionFilePathSetter = all.get("v1MotionFilePathSetter");
        this.v1MotionNameGetter = all.get("v1MotionNameGetter");
        this.v1MotionGroupGetter = all.get("v1MotionGroupGetter");
        this.v1MotionGroupSetter = all.get("v1MotionGroupSetter");
        this.v1MotionDurationMsGetter = all.get("v1MotionDurationMsGetter");
        this.v1MotionLoopGetter = all.get("v1MotionLoopGetter");
        this.v1MotionLoopSetter = all.get("v1MotionLoopSetter");
        this.v1MotionFadeInLoopGetter = all.get("v1MotionFadeInLoopGetter");
        this.v1MotionFadeInLoopSetter = all.get("v1MotionFadeInLoopSetter");
        this.v1MotionFadeInOrigGetter = all.get("v1MotionFadeInOrigGetter");
        this.v1MotionFadeOutOrigGetter = all.get("v1MotionFadeOutOrigGetter");
        this.v1MotionFadeInRewriteGetter = all.get("v1MotionFadeInRewriteGetter");
        this.v1MotionFadeOutRewriteGetter = all.get("v1MotionFadeOutRewriteGetter");
        this.v1MotionFadeInRewriteSetter = all.get("v1MotionFadeInRewriteSetter");
        this.v1MotionFadeOutRewriteSetter = all.get("v1MotionFadeOutRewriteSetter");
        this.v1MotionSoundPathGetter = all.get("v1MotionSoundPathGetter");
        this.v1MotionSetSoundFileMethod = all.get("v1MotionSetSoundFileMethod");
        this.v1MotionRemoveSoundFileMethod = all.get("v1MotionRemoveSoundFileMethod");
        this.v1MotionInitMethod = all.get("v1MotionInitMethod");
        this.v1MotionSetupMethod = all.get("v1MotionSetupMethod");
        this.v1MotionManagerClass = all.get("v1MotionManagerClass");
        this.v1MotionManagerStopMethod = all.get("v1MotionManagerStopMethod");
    }

    static Optional<OwMotionHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwMotionHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "OW Motion host profile is not reviewed for version: " + version));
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

    String projectClass() {
        return projectClass;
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

    String appProjectMotionStoreGetter() {
        return appProjectMotionStoreGetter;
    }

    String appProjectImportMotionMethod() {
        return appProjectImportMotionMethod;
    }

    String appProjectDeleteMotionMethod() {
        return appProjectDeleteMotionMethod;
    }

    String appProjectMotionGroupNameMethod() {
        return appProjectMotionGroupNameMethod;
    }

    String appProjectListMotionsMethod() {
        return appProjectListMotionsMethod;
    }

    String motionTreeClass() {
        return motionTreeClass;
    }

    String motionEntryClass() {
        return motionEntryClass;
    }

    String motionEntrySdkWrapperGetter() {
        return motionEntrySdkWrapperGetter;
    }

    String motionEntryFileInfoGetter() {
        return motionEntryFileInfoGetter;
    }

    String motionEntrySettingGetter() {
        return motionEntrySettingGetter;
    }

    String motionEntryFileGetter() {
        return motionEntryFileGetter;
    }

    String motionEntryDurationGetter() {
        return motionEntryDurationGetter;
    }

    String motionEntryLoopGetter() {
        return motionEntryLoopGetter;
    }

    String motionEntryLoopSetter() {
        return motionEntryLoopSetter;
    }

    String motionEntryFadeInLoopGetter() {
        return motionEntryFadeInLoopGetter;
    }

    String motionEntryFadeInLoopSetter() {
        return motionEntryFadeInLoopSetter;
    }

    String motionEntryEventsGetter() {
        return motionEntryEventsGetter;
    }

    String motionEntryFadeInOriginalGetter() {
        return motionEntryFadeInOriginalGetter;
    }

    String motionEntryFadeOutOriginalGetter() {
        return motionEntryFadeOutOriginalGetter;
    }

    String motionEntrySetFadeInOverrideMethod() {
        return motionEntrySetFadeInOverrideMethod;
    }

    String motionEntrySetFadeOutOverrideMethod() {
        return motionEntrySetFadeOutOverrideMethod;
    }

    String motionEntryClearFadeInOverrideMethod() {
        return motionEntryClearFadeInOverrideMethod;
    }

    String motionEntryClearFadeOutOverrideMethod() {
        return motionEntryClearFadeOutOverrideMethod;
    }

    String motionEntryBindSoundMethod() {
        return motionEntryBindSoundMethod;
    }

    String motionFileInfoClass() {
        return motionFileInfoClass;
    }

    String motionFileInfoPathGetter() {
        return motionFileInfoPathGetter;
    }

    String motionFileInfoNameGetter() {
        return motionFileInfoNameGetter;
    }

    String motionSettingClass() {
        return motionSettingClass;
    }

    String motionSettingFadeInOverrideMsGetter() {
        return motionSettingFadeInOverrideMsGetter;
    }

    String motionSettingFadeOutOverrideMsGetter() {
        return motionSettingFadeOutOverrideMsGetter;
    }

    String motionSettingSoundPathGetter() {
        return motionSettingSoundPathGetter;
    }

    String motionSettingSoundPathSetter() {
        return motionSettingSoundPathSetter;
    }

    String motionSettingSoundFileGetter() {
        return motionSettingSoundFileGetter;
    }

    String motionStoreClass() {
        return motionStoreClass;
    }

    String motionStoreGroupsGetter() {
        return motionStoreGroupsGetter;
    }

    String motionStoreAllMotionsGetter() {
        return motionStoreAllMotionsGetter;
    }

    String motionStoreGroupOfMotionMethod() {
        return motionStoreGroupOfMotionMethod;
    }

    String motionStoreAssignGroupMethod() {
        return motionStoreAssignGroupMethod;
    }

    String motionGroupClass() {
        return motionGroupClass;
    }

    String motionGroupNameGetter() {
        return motionGroupNameGetter;
    }

    String motionGroupMotionsGetter() {
        return motionGroupMotionsGetter;
    }

    String previewControllerClass() {
        return previewControllerClass;
    }

    String previewControllerMotionManagerGetter() {
        return previewControllerMotionManagerGetter;
    }

    String previewControllerStartMotionMethod() {
        return previewControllerStartMotionMethod;
    }

    String motionManagerClass() {
        return motionManagerClass;
    }

    String motionManagerIsFinishedMethod() {
        return motionManagerIsFinishedMethod;
    }

    String motionManagerStopMethod() {
        return motionManagerStopMethod;
    }

    String motionManagerStopSoundMethod() {
        return motionManagerStopSoundMethod;
    }

    String motionSdkWrapperClass() {
        return motionSdkWrapperClass;
    }

    String previewWidgetClass() {
        return previewWidgetClass;
    }

    String previewWidgetHintBoardGetter() {
        return previewWidgetHintBoardGetter;
    }

    String previewWidgetStartMotionMethod() {
        return previewWidgetStartMotionMethod;
    }

    String previewWidgetMotionManagerGetter() {
        return previewWidgetMotionManagerGetter;
    }

    String hintBoardClass() {
        return hintBoardClass;
    }

    String hintBoardEntityGetter() {
        return hintBoardEntityGetter;
    }

    String eventMessageClass() {
        return eventMessageClass;
    }

    String eventMessageAddTimeGetter() {
        return eventMessageAddTimeGetter;
    }

    String v1ProjectMotionsGetter() {
        return v1ProjectMotionsGetter;
    }

    String v1ProjectAddMotionsMethod() {
        return v1ProjectAddMotionsMethod;
    }

    String v1MotionBaseClass() {
        return v1MotionBaseClass;
    }

    String v1MotionClass() {
        return v1MotionClass;
    }

    String v1MotionFilePathGetter() {
        return v1MotionFilePathGetter;
    }

    String v1MotionFilePathSetter() {
        return v1MotionFilePathSetter;
    }

    String v1MotionNameGetter() {
        return v1MotionNameGetter;
    }

    String v1MotionGroupGetter() {
        return v1MotionGroupGetter;
    }

    String v1MotionGroupSetter() {
        return v1MotionGroupSetter;
    }

    String v1MotionDurationMsGetter() {
        return v1MotionDurationMsGetter;
    }

    String v1MotionLoopGetter() {
        return v1MotionLoopGetter;
    }

    String v1MotionLoopSetter() {
        return v1MotionLoopSetter;
    }

    String v1MotionFadeInLoopGetter() {
        return v1MotionFadeInLoopGetter;
    }

    String v1MotionFadeInLoopSetter() {
        return v1MotionFadeInLoopSetter;
    }

    String v1MotionFadeInOrigGetter() {
        return v1MotionFadeInOrigGetter;
    }

    String v1MotionFadeOutOrigGetter() {
        return v1MotionFadeOutOrigGetter;
    }

    String v1MotionFadeInRewriteGetter() {
        return v1MotionFadeInRewriteGetter;
    }

    String v1MotionFadeOutRewriteGetter() {
        return v1MotionFadeOutRewriteGetter;
    }

    String v1MotionFadeInRewriteSetter() {
        return v1MotionFadeInRewriteSetter;
    }

    String v1MotionFadeOutRewriteSetter() {
        return v1MotionFadeOutRewriteSetter;
    }

    String v1MotionSoundPathGetter() {
        return v1MotionSoundPathGetter;
    }

    String v1MotionSetSoundFileMethod() {
        return v1MotionSetSoundFileMethod;
    }

    String v1MotionRemoveSoundFileMethod() {
        return v1MotionRemoveSoundFileMethod;
    }

    String v1MotionInitMethod() {
        return v1MotionInitMethod;
    }

    String v1MotionSetupMethod() {
        return v1MotionSetupMethod;
    }

    String v1MotionManagerClass() {
        return v1MotionManagerClass;
    }

    String v1MotionManagerStopMethod() {
        return v1MotionManagerStopMethod;
    }
}
