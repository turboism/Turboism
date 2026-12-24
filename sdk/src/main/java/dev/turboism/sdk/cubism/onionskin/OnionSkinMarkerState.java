package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * Immutable snapshot of Onion Skin markers on the active animation scene.
 *
 * @param frames sorted unique frame numbers containing Onion Skin markers
 * @param locked whether Onion Skin markers are locked on the active scene
 * @param sceneAvailable whether an active animation scene backs this marker state
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinMarkerState(List<Integer> frames, boolean locked, boolean sceneAvailable) {

    /**
     * Normalizes marker frames into an immutable sorted distinct list.
     *
     * @param frames frame numbers containing Onion Skin markers
     * @param locked whether Onion Skin markers are locked on the active scene
     * @param sceneAvailable whether an active animation scene backs this marker state
     */
    public OnionSkinMarkerState {
        frames =
                frames == null ? List.of() : frames.stream().distinct().sorted().toList();
    }

    /**
     * Returns an empty marker state for when no animation scene is active.
     *
     * @return unavailable marker state
     */
    public static OnionSkinMarkerState unavailable() {
        return new OnionSkinMarkerState(List.of(), false, false);
    }
}
