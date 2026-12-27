package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of track-level temporary MotionSync state backed by
 * {@code CSceneSource.getTemporaryMotionSyncSettingMap()} and
 * {@code CTemporaryMotionSyncSettingMap} for {@link AnimationTrackKind#LIVE2D_MODEL} and
 * {@link AnimationTrackKind#MOC3} tracks.
 *
 * @param accessibleSetting currently effective MotionSync setting for this track
 *     ({@code getAccessibleSource(CTrackGuid)}), or empty when none is available
 * @param referredSettings ordered list of MotionSync settings referenced by this track
 *     ({@code getReferredSources(CTrackGuid)})
 * @param temporarySettings ordered list of temporary override settings loaded on this track
 *     ({@code getCurrentTemporarySetting(CTrackGuid)} filtered by {@code isTemporary$cubism})
 * @param temporary {@code true} when {@link #accessibleSetting()} is a temporary track override
 *     rather than a setting inherited from the source {@code .cmo3} model
 */
@CubismEditor(from = "5.0.00")
public record AnimationTrackMotionSyncState(
        Optional<MotionSyncSettings.Setting> accessibleSetting,
        List<MotionSyncSettings.Setting> referredSettings,
        List<MotionSyncSettings.Setting> temporarySettings,
        boolean temporary) {

    /**
     * Validates and defensively copies a track-level MotionSync state snapshot.
     *
     * @param accessibleSetting currently effective MotionSync setting for this track
     * @param referredSettings ordered list of referenced MotionSync settings
     * @param temporarySettings ordered list of temporary override settings
     * @param temporary whether {@code accessibleSetting} is a temporary override
     * @throws NullPointerException when {@code accessibleSetting}, {@code referredSettings},
     *     {@code temporarySettings}, or any list element is {@code null}
     */
    public AnimationTrackMotionSyncState {
        Objects.requireNonNull(accessibleSetting, "accessibleSetting");
        Objects.requireNonNull(referredSettings, "referredSettings");
        Objects.requireNonNull(temporarySettings, "temporarySettings");
        referredSettings = List.copyOf(referredSettings);
        temporarySettings = List.copyOf(temporarySettings);
    }
}
