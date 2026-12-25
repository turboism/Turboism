package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Reference from an animation scene track to a resource entry in the animation document.
 *
 * @param sceneGuid GUID of the referencing scene
 * @param sceneName display name of the referencing scene
 * @param trackGuid GUID of the referencing track
 * @param trackName display name of the referencing track
 */
@CubismEditor
public record AnimationResourceTrackRef(String sceneGuid, String sceneName, String trackGuid, String trackName) {

    /**
     * Validates non-null track reference metadata.
     *
     * @param sceneGuid GUID of the referencing scene
     * @param sceneName display name of the referencing scene
     * @param trackGuid GUID of the referencing track
     * @param trackName display name of the referencing track
     */
    public AnimationResourceTrackRef {
        sceneGuid = Objects.requireNonNull(sceneGuid, "sceneGuid");
        sceneName = Objects.requireNonNull(sceneName, "sceneName");
        trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
        trackName = Objects.requireNonNull(trackName, "trackName");
    }
}
