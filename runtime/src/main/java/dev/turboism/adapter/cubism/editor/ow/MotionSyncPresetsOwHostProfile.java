package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from
 * {@code target-classes/motionsync-presets-ow.json} via {@link CubismVersionAdapter} and
 * {@link ReviewedResourceTable}.
 *
 * <p>All obfuscated Cubism class, field, and method names for {@code MotionSyncPresetManager},
 * {@code MotionSyncPreset}, the standalone {@code .motionsync3.json} codec, and
 * {@code OWData_MotionSync} (including {@code 5.2.00+} {@code getAnalyzedResult} version gating)
 * are externalized in the v2 host table.</p>
 */
final class MotionSyncPresetsOwHostProfile {

    static final String TABLE = "motionsync-presets-ow";
    static final String JSON_PARSE_MODE_LEGACY = "legacy";
    static final String JSON_PARSE_MODE_WITH_LOGGER = "withLogger";

    private static final CubismVersionAdapter<MotionSyncPresetsOwHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, MotionSyncPresetsOwHostProfile::reviewed);

    private final String version;
    private final String presetManagerClass;
    private final String presetManagerDefaultUrlGetter;
    private final String presetManagerUserFileGetter;
    private final String presetManagerExistedNamesMethod;
    private final String presetManagerExistedIdsMethod;
    private final String presetManagerSaveToFileMethod;
    private final String presetManagerExportToXmlMethod;
    private final String presetManagerExportToJsonMethod;
    private final String presetManagerInitializePresetsMethod;
    private final String presetManagerAddPresetMethod;
    private final String presetManagerRenamePresetMethod;
    private final String presetManagerDeletePresetsMethod;
    private final String presetManagerFilterDefaultIdsMethod;
    private final String presetManagerGetByIdMethod;
    private final String presetManagerGetByNameMethod;
    private final String presetManagerGetListByTypeMethod;
    private final String presetManagerHasCustomizedMethod;
    private final String presetClass;
    private final String presetGetIdMethod;
    private final String presetGetNameMethod;
    private final String presetSetNameMethod;
    private final String presetGetGuidMethod;
    private final String presetGetMappingMethod;
    private final String presetSetMappingMethod;
    private final String presetIdClass;
    private final String presetIdStringMethod;
    private final String jsonCodecClass;
    private final String jsonCodecSingletonField;
    private final String jsonCodecFormatMethod;
    private final String jsonCodecParseMethod;
    private final String jsonParseMode;
    private final String jsonParseLoggerHolderClass;
    private final String jsonParseLoggerHolderField;
    private final String jsonParseLoggerGetter;
    private final String jsonParseLoggerType;
    private final String owProjectClass;
    private final String owProjectAppProjectGetter;
    private final String owProjectMotionSyncOwner;
    private final String owProjectMotionSyncGetter;
    private final String owMotionSyncClass;
    private final String owMotionSyncFilePathGetter;
    private final String owMotionSyncAudioFileGetter;
    private final String owMotionSyncPlayingPosGetter;
    private final String owMotionSyncRepeatGetter;
    private final String owMotionSyncRepeatSetter;
    private final String owMotionSyncPlayingGetter;
    private final String owMotionSyncPlayingSetter;
    private final String owMotionSyncSelectedSettingGetter;
    private final String owMotionSyncUpdateAudioMethod;
    private final String owMotionSyncClearAudioMethod;
    private final String owMotionSyncUpdateClipStateMethod;
    private final String owMotionSyncUpdateSelectedSettingMethod;
    private final String owMotionSyncStopClipMethod;
    private final String owMotionSyncCloseClipMethod;
    private final String owMotionSyncRestartClipMethod;
    private final String owMotionSyncResumeClipMethod;
    private final String owMotionSyncResetClipPosMethod;
    private final boolean analyzedResultSupported;
    private final String owMotionSyncAnalyzedResultGetter;
    private final String owAnalyzedResultClass;
    private final String owAnalyzedResultFrameCountMethod;
    private final String owAnalyzedResultIsEmptyMethod;
    private final String owAnalyzedResultParamIdsMethod;
    private final String owAnalyzedResultFrameValueMethod;

    private MotionSyncPresetsOwHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> allValues = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.presetManagerClass = facts.value("presetManagerClass");
        this.presetManagerDefaultUrlGetter = facts.value("presetManagerDefaultUrlGetter");
        this.presetManagerUserFileGetter = facts.value("presetManagerUserFileGetter");
        this.presetManagerExistedNamesMethod = facts.value("presetManagerExistedNamesMethod");
        this.presetManagerExistedIdsMethod = facts.value("presetManagerExistedIdsMethod");
        this.presetManagerSaveToFileMethod = facts.value("presetManagerSaveToFileMethod");
        this.presetManagerExportToXmlMethod = facts.value("presetManagerExportToXmlMethod");
        this.presetManagerExportToJsonMethod = facts.value("presetManagerExportToJsonMethod");
        this.presetManagerInitializePresetsMethod = facts.value("presetManagerInitializePresetsMethod");
        this.presetManagerAddPresetMethod = facts.value("presetManagerAddPresetMethod");
        this.presetManagerRenamePresetMethod = facts.value("presetManagerRenamePresetMethod");
        this.presetManagerDeletePresetsMethod = facts.value("presetManagerDeletePresetsMethod");
        this.presetManagerFilterDefaultIdsMethod = facts.value("presetManagerFilterDefaultIdsMethod");
        this.presetManagerGetByIdMethod = facts.value("presetManagerGetByIdMethod");
        this.presetManagerGetByNameMethod = facts.value("presetManagerGetByNameMethod");
        this.presetManagerGetListByTypeMethod = facts.value("presetManagerGetListByTypeMethod");
        this.presetManagerHasCustomizedMethod = facts.value("presetManagerHasCustomizedMethod");
        this.presetClass = facts.value("presetClass");
        this.presetGetIdMethod = facts.value("presetGetIdMethod");
        this.presetGetNameMethod = facts.value("presetGetNameMethod");
        this.presetSetNameMethod = facts.value("presetSetNameMethod");
        this.presetGetGuidMethod = facts.value("presetGetGuidMethod");
        this.presetGetMappingMethod = facts.value("presetGetMappingMethod");
        this.presetSetMappingMethod = facts.value("presetSetMappingMethod");
        this.presetIdClass = facts.value("presetIdClass");
        this.presetIdStringMethod = facts.value("presetIdStringMethod");
        this.jsonCodecClass = facts.value("jsonCodecClass");
        this.jsonCodecSingletonField = facts.value("jsonCodecSingletonField");
        this.jsonCodecFormatMethod = facts.value("jsonCodecFormatMethod");
        this.jsonCodecParseMethod = facts.value("jsonCodecParseMethod");
        this.jsonParseMode = facts.value("jsonParseMode");
        this.jsonParseLoggerHolderClass = allValues.get("jsonParseLoggerHolderClass");
        this.jsonParseLoggerHolderField = allValues.get("jsonParseLoggerHolderField");
        this.jsonParseLoggerGetter = allValues.get("jsonParseLoggerGetter");
        this.jsonParseLoggerType = allValues.get("jsonParseLoggerType");
        this.owProjectClass = facts.value("owProjectClass");
        this.owProjectAppProjectGetter = allValues.get("owProjectAppProjectGetter");
        this.owProjectMotionSyncOwner = facts.value("owProjectMotionSyncOwner");
        this.owProjectMotionSyncGetter = facts.value("owProjectMotionSyncGetter");
        this.owMotionSyncClass = facts.value("owMotionSyncClass");
        this.owMotionSyncFilePathGetter = facts.value("owMotionSyncFilePathGetter");
        this.owMotionSyncAudioFileGetter = facts.value("owMotionSyncAudioFileGetter");
        this.owMotionSyncPlayingPosGetter = facts.value("owMotionSyncPlayingPosGetter");
        this.owMotionSyncRepeatGetter = facts.value("owMotionSyncRepeatGetter");
        this.owMotionSyncRepeatSetter = facts.value("owMotionSyncRepeatSetter");
        this.owMotionSyncPlayingGetter = facts.value("owMotionSyncPlayingGetter");
        this.owMotionSyncPlayingSetter = facts.value("owMotionSyncPlayingSetter");
        this.owMotionSyncSelectedSettingGetter = facts.value("owMotionSyncSelectedSettingGetter");
        this.owMotionSyncUpdateAudioMethod = facts.value("owMotionSyncUpdateAudioMethod");
        this.owMotionSyncClearAudioMethod = facts.value("owMotionSyncClearAudioMethod");
        this.owMotionSyncUpdateClipStateMethod = facts.value("owMotionSyncUpdateClipStateMethod");
        this.owMotionSyncUpdateSelectedSettingMethod = facts.value("owMotionSyncUpdateSelectedSettingMethod");
        this.owMotionSyncStopClipMethod = facts.value("owMotionSyncStopClipMethod");
        this.owMotionSyncCloseClipMethod = facts.value("owMotionSyncCloseClipMethod");
        this.owMotionSyncRestartClipMethod = facts.value("owMotionSyncRestartClipMethod");
        this.owMotionSyncResumeClipMethod = facts.value("owMotionSyncResumeClipMethod");
        this.owMotionSyncResetClipPosMethod = facts.value("owMotionSyncResetClipPosMethod");
        this.analyzedResultSupported = Boolean.parseBoolean(facts.value("analyzedResultSupported"));
        this.owMotionSyncAnalyzedResultGetter = allValues.get("owMotionSyncAnalyzedResultGetter");
        this.owAnalyzedResultClass = allValues.get("owAnalyzedResultClass");
        this.owAnalyzedResultFrameCountMethod = allValues.get("owAnalyzedResultFrameCountMethod");
        this.owAnalyzedResultIsEmptyMethod = allValues.get("owAnalyzedResultIsEmptyMethod");
        this.owAnalyzedResultParamIdsMethod = allValues.get("owAnalyzedResultParamIdsMethod");
        this.owAnalyzedResultFrameValueMethod = allValues.get("owAnalyzedResultFrameValueMethod");
    }

    private static MotionSyncPresetsOwHostProfile reviewed(final CubismVersionAdapter.VersionFacts facts) {
        return new MotionSyncPresetsOwHostProfile(facts);
    }

    static Optional<MotionSyncPresetsOwHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static MotionSyncPresetsOwHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "MotionSync preset & OW host profile is not reviewed for version: " + version));
    }

    static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    String version() {
        return version;
    }

    String presetManagerClass() {
        return presetManagerClass;
    }

    String presetManagerDefaultUrlGetter() {
        return presetManagerDefaultUrlGetter;
    }

    String presetManagerUserFileGetter() {
        return presetManagerUserFileGetter;
    }

    String presetManagerExistedNamesMethod() {
        return presetManagerExistedNamesMethod;
    }

    String presetManagerExistedIdsMethod() {
        return presetManagerExistedIdsMethod;
    }

    String presetManagerSaveToFileMethod() {
        return presetManagerSaveToFileMethod;
    }

    String presetManagerExportToXmlMethod() {
        return presetManagerExportToXmlMethod;
    }

    String presetManagerExportToJsonMethod() {
        return presetManagerExportToJsonMethod;
    }

    String presetManagerInitializePresetsMethod() {
        return presetManagerInitializePresetsMethod;
    }

    String presetManagerAddPresetMethod() {
        return presetManagerAddPresetMethod;
    }

    String presetManagerRenamePresetMethod() {
        return presetManagerRenamePresetMethod;
    }

    String presetManagerDeletePresetsMethod() {
        return presetManagerDeletePresetsMethod;
    }

    String presetManagerFilterDefaultIdsMethod() {
        return presetManagerFilterDefaultIdsMethod;
    }

    String presetManagerGetByIdMethod() {
        return presetManagerGetByIdMethod;
    }

    String presetManagerGetByNameMethod() {
        return presetManagerGetByNameMethod;
    }

    String presetManagerGetListByTypeMethod() {
        return presetManagerGetListByTypeMethod;
    }

    String presetManagerHasCustomizedMethod() {
        return presetManagerHasCustomizedMethod;
    }

    String presetClass() {
        return presetClass;
    }

    String presetGetIdMethod() {
        return presetGetIdMethod;
    }

    String presetGetNameMethod() {
        return presetGetNameMethod;
    }

    String presetSetNameMethod() {
        return presetSetNameMethod;
    }

    String presetGetGuidMethod() {
        return presetGetGuidMethod;
    }

    String presetGetMappingMethod() {
        return presetGetMappingMethod;
    }

    String presetSetMappingMethod() {
        return presetSetMappingMethod;
    }

    String presetIdClass() {
        return presetIdClass;
    }

    String presetIdStringMethod() {
        return presetIdStringMethod;
    }

    String jsonCodecClass() {
        return jsonCodecClass;
    }

    String jsonCodecSingletonField() {
        return jsonCodecSingletonField;
    }

    String jsonCodecFormatMethod() {
        return jsonCodecFormatMethod;
    }

    String jsonCodecParseMethod() {
        return jsonCodecParseMethod;
    }

    String jsonParseMode() {
        return jsonParseMode;
    }

    boolean usesParseLogger() {
        return JSON_PARSE_MODE_WITH_LOGGER.equals(jsonParseMode);
    }

    String jsonParseLoggerHolderClass() {
        return jsonParseLoggerHolderClass;
    }

    String jsonParseLoggerHolderField() {
        return jsonParseLoggerHolderField;
    }

    String jsonParseLoggerGetter() {
        return jsonParseLoggerGetter;
    }

    String jsonParseLoggerType() {
        return jsonParseLoggerType;
    }

    String owProjectClass() {
        return owProjectClass;
    }

    String owProjectAppProjectGetter() {
        return owProjectAppProjectGetter;
    }

    String owProjectMotionSyncOwner() {
        return owProjectMotionSyncOwner;
    }

    String owProjectMotionSyncGetter() {
        return owProjectMotionSyncGetter;
    }

    String owMotionSyncClass() {
        return owMotionSyncClass;
    }

    String owMotionSyncFilePathGetter() {
        return owMotionSyncFilePathGetter;
    }

    String owMotionSyncAudioFileGetter() {
        return owMotionSyncAudioFileGetter;
    }

    String owMotionSyncPlayingPosGetter() {
        return owMotionSyncPlayingPosGetter;
    }

    String owMotionSyncRepeatGetter() {
        return owMotionSyncRepeatGetter;
    }

    String owMotionSyncRepeatSetter() {
        return owMotionSyncRepeatSetter;
    }

    String owMotionSyncPlayingGetter() {
        return owMotionSyncPlayingGetter;
    }

    String owMotionSyncPlayingSetter() {
        return owMotionSyncPlayingSetter;
    }

    String owMotionSyncSelectedSettingGetter() {
        return owMotionSyncSelectedSettingGetter;
    }

    String owMotionSyncUpdateAudioMethod() {
        return owMotionSyncUpdateAudioMethod;
    }

    String owMotionSyncClearAudioMethod() {
        return owMotionSyncClearAudioMethod;
    }

    String owMotionSyncUpdateClipStateMethod() {
        return owMotionSyncUpdateClipStateMethod;
    }

    String owMotionSyncUpdateSelectedSettingMethod() {
        return owMotionSyncUpdateSelectedSettingMethod;
    }

    String owMotionSyncStopClipMethod() {
        return owMotionSyncStopClipMethod;
    }

    String owMotionSyncCloseClipMethod() {
        return owMotionSyncCloseClipMethod;
    }

    String owMotionSyncRestartClipMethod() {
        return owMotionSyncRestartClipMethod;
    }

    String owMotionSyncResumeClipMethod() {
        return owMotionSyncResumeClipMethod;
    }

    String owMotionSyncResetClipPosMethod() {
        return owMotionSyncResetClipPosMethod;
    }

    boolean analyzedResultSupported() {
        return analyzedResultSupported;
    }

    String owMotionSyncAnalyzedResultGetter() {
        return owMotionSyncAnalyzedResultGetter;
    }

    String owAnalyzedResultClass() {
        return owAnalyzedResultClass;
    }

    String owAnalyzedResultFrameCountMethod() {
        return owAnalyzedResultFrameCountMethod;
    }

    String owAnalyzedResultIsEmptyMethod() {
        return owAnalyzedResultIsEmptyMethod;
    }

    String owAnalyzedResultParamIdsMethod() {
        return owAnalyzedResultParamIdsMethod;
    }

    String owAnalyzedResultFrameValueMethod() {
        return owAnalyzedResultFrameValueMethod;
    }
}
