package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class AnimationFormAndBindingContractsTest {

    @Test
    void formAnimationRecordsValidateInputsAndDefensivelyCopyCollections() {
        final AnimationFormPoint p0 = new AnimationFormPoint(1.5, -2.5);
        assertEquals(1.5, p0.x());
        assertEquals(-2.5, p0.y());
        assertThrows(IllegalArgumentException.class, () -> new AnimationFormPoint(Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new AnimationFormPoint(0.0, Double.POSITIVE_INFINITY));

        final List<AnimationFormPoint> points = new ArrayList<>(List.of(p0));
        final AnimationFormKeyframe kf = new AnimationFormKeyframe(12, points);
        points.clear();
        assertEquals(12, kf.frame());
        assertEquals(1, kf.points().size());

        final AnimationFormObjectTrack track =
                new AnimationFormObjectTrack("guid-1", "ArtMesh1", AnimationFormScope.LOCAL, List.of(kf));
        assertEquals("guid-1", track.objectGuid());
        assertEquals("ArtMesh1", track.objectName());
        assertEquals(AnimationFormScope.LOCAL, track.scope());
        assertEquals(1, track.keyframes().size());

        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormObjectTrack(" ", "ArtMesh1", AnimationFormScope.GLOBAL, List.of()));

        final AnimationFormEditEffect editEffect = new AnimationFormEditEffect(true, false, true);
        assertEquals(true, editEffect.applyEditResult());
        assertEquals(false, editEffect.localFormAnimation());
        assertEquals(true, editEffect.flattenView());

        final List<AnimationFormPoint> origPoints = new ArrayList<>(List.of(new AnimationFormPoint(0.0, 0.0)));
        final AnimationFormKeyframe kfWithOrig = new AnimationFormKeyframe(24, List.of(p0), origPoints);
        origPoints.clear();
        assertEquals(1, kfWithOrig.originalPoints().size());
        assertEquals(0.0, kfWithOrig.originalPoints().get(0).x());
        assertEquals(List.of(), kf.originalPoints());

        final AnimationFormObjectTrack extendedTrack = new AnimationFormObjectTrack(
                "guid-2",
                "Warp1",
                AnimationFormScope.GLOBAL,
                List.of(kfWithOrig),
                java.util.Optional.of("parent-1"),
                java.util.Optional.of(true));
        assertEquals(java.util.Optional.of("parent-1"), extendedTrack.parentDeformerGuid());
        assertEquals(java.util.Optional.of(true), extendedTrack.topologyMatched());
        assertEquals(java.util.Optional.empty(), track.parentDeformerGuid());
        assertEquals(java.util.Optional.empty(), track.topologyMatched());

        final AnimationFormAnimation minimalForm = () -> List.of(extendedTrack);
        assertEquals(
                java.util.Optional.empty(), minimalForm.timeRemappingAttribute("guid-2", AnimationFormScope.GLOBAL));
        assertEquals(java.util.Optional.of(true), minimalForm.isSameTopology("guid-2", AnimationFormScope.GLOBAL));
        assertEquals(java.util.Optional.empty(), minimalForm.interpolatedForm("guid-2", AnimationFormScope.GLOBAL, 12));
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimalForm.resetKeyframe("guid-2", AnimationFormScope.GLOBAL, 24));
    }

    @Test
    void trackAssetBindingFactoriesValidateVariants() {
        final UserFileHandle readHandle = new FakeFileHandle("g-1", "bgm.wav", UserFileMode.READ);
        final AnimationTrackAssetBinding.FileAsset fileAsset = AnimationTrackAssetBinding.ofFile(readHandle);
        assertEquals(readHandle, fileAsset.file());
        assertThrows(
                IllegalArgumentException.class,
                () -> AnimationTrackAssetBinding.ofFile(new FakeFileHandle("g-2", "out.wav", UserFileMode.WRITE)));

        final AnimationTrackAssetBinding.TextAsset textAsset = AnimationTrackAssetBinding.ofText("Subtitle");
        assertEquals("Subtitle", textAsset.text());
        assertThrows(NullPointerException.class, () -> AnimationTrackAssetBinding.ofText(null));

        final AnimationTrackAssetBinding.SceneReference sceneRef = AnimationTrackAssetBinding.ofScene("scene-guid-2");
        assertEquals("scene-guid-2", sceneRef.sceneGuid());
        assertThrows(IllegalArgumentException.class, () -> AnimationTrackAssetBinding.ofScene("  "));
    }

    private record FakeFileHandle(String id, String displayName, UserFileMode mode) implements UserFileHandle {
        @Override
        public UserFileLifetime lifetime() {
            return UserFileLifetime.UNTIL_DISABLE;
        }

        @Override
        public UserFileHandleState state() {
            return UserFileHandleState.ACTIVE;
        }

        @Override
        public void revoke() {}

        @Override
        public void close() {}
    }
}
