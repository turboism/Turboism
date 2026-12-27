package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable projection of a model or MOC3 {@link AnimationTrack}'s scene-level temporary MotionSync
 * state ({@code CTemporaryMotionSyncSettingMap}).
 *
 * @param accessibleSetting the active MotionSync setting currently resolved for this track via
 *     {@code getAccessibleSource(CTrackGuid)}, or empty when none is accessible
 * @param accessibleSettingTemporary whether {@code accessibleSetting} is marked temporary by
 *     {@code isTemporary$cubism(CTrackGuid, CMotionSyncSettingSource)}
 * @param referredSettings ordered settings referred to by this track via
 *     {@code getReferredSources(CTrackGuid)}
 * @param temporarySettings ordered temporary settings loaded on this track from
 *     {@code getCurrentTemporarySetting(CTrackGuid)} filtered to entries where
 *     {@code isTemporary$cubism(CTrackGuid, CMotionSyncSettingSource)} is {@code true}
 */
@CubismEditor(from = "5.0.00")
public record AnimationTrackMotionSyncState(
        Optional<MotionSyncSettings.Setting> accessibleSetting,
        boolean accessibleSettingTemporary,
        List<MotionSyncSettings.Setting> referredSettings,
        List<MotionSyncSettings.Setting> temporarySettings) {

    /**
     * Validates and defensively copies a track-level MotionSync state projection.
     *
     * @param accessibleSetting the active accessible MotionSync setting, if any
     * @param accessibleSettingTemporary whether {@code accessibleSetting} is temporary
     * @param referredSettings ordered referred settings for the track
     * @param temporarySettings ordered temporary settings loaded on the track
     */
    public AnimationTrackMotionSyncState {
        Objects.requireNonNull(accessibleSetting, "accessibleSetting");
        Objects.requireNonNull(referredSettings, "referredSettings");
        Objects.requireNonNull(temporarySettings, "temporarySettings");
        if (accessibleSetting.isEmpty() && accessibleSettingTemporary) {
            throw new IllegalArgumentException(
                    "accessibleSettingTemporary cannot be true when accessibleSetting is empty");
        }
        referredSettings = List.copyOf(referredSettings);
        temporarySettings = List.copyOf(temporarySettings);
    }

    /**
     * Returns whether this track currently has any temporary MotionSync settings loaded.
     *
     * @return {@code true} when {@link #temporarySettings()} is non-empty
     */
    public boolean hasTemporarySettings() {
        return !temporarySettings.isEmpty();
    }
}
