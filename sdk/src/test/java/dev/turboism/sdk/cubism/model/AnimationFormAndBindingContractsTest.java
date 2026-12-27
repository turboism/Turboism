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
        assertEquals(
                java.util.Optional.empty(), minimalForm.interpolatedFormState("guid-2", AnimationFormScope.GLOBAL, 12));
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimalForm.resetKeyframe("guid-2", AnimationFormScope.GLOBAL, 24));
    }

    @Test
    void formStateAndPatchValidateRangesAndCopyCollections() {
        final AnimationFormPoint p0 = new AnimationFormPoint(1.0, 2.0);
        final Color mul = new Color(0.5f, 0.25f, 0.75f, 1.0f);
        final Color scr = new Color(0.1f, 0.2f, 0.3f, 0.4f);
        final RotationDeformerForm rot = new RotationDeformerForm(15.0f, 10.0f, -5.0f, 1.25f, true, false);
        final ArtPathPoint ap0 =
                new ArtPathPoint(java.util.Optional.of("pt-1"), new Point2(3.0f, 4.0f), 8.0f, 0.9f, mul, true);

        final List<AnimationFormPoint> mutablePts = new ArrayList<>(List.of(p0));
        final List<ArtPathPoint> mutableArtPath = new ArrayList<>(List.of(ap0));
        final AnimationFormState state = new AnimationFormState(
                mutablePts,
                java.util.Optional.of(500),
                java.util.Optional.of(0.8f),
                java.util.Optional.of(mul),
                java.util.Optional.of(scr),
                java.util.Optional.of(rot),
                java.util.Optional.of(mutableArtPath));
        mutablePts.clear();
        mutableArtPath.clear();
        assertEquals(1, state.points().size());
        assertEquals(java.util.Optional.of(500), state.drawOrder());
        assertEquals(java.util.Optional.of(0.8f), state.opacity());
        assertEquals(java.util.Optional.of(mul), state.multiplyColor());
        assertEquals(java.util.Optional.of(scr), state.screenColor());
        assertEquals(java.util.Optional.of(rot), state.rotation());
        assertEquals(1, state.artPathPoints().orElseThrow().size());

        final AnimationFormState pointsOnly = AnimationFormState.ofPoints(List.of(p0));
        assertEquals(List.of(p0), pointsOnly.points());
        assertEquals(java.util.Optional.empty(), pointsOnly.drawOrder());
        assertEquals(java.util.Optional.empty(), pointsOnly.opacity());

        // Range validation on AnimationFormState
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.of(-1),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.of(1001),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.empty(),
                        java.util.Optional.of(Float.NaN),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.empty(),
                        java.util.Optional.of(1.5f),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.of(new Color(1.2f, 0.0f, 0.0f, 1.0f)),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(p0),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.of(new Color(-0.1f, 0.0f, 0.0f, 1.0f)),
                        java.util.Optional.empty(),
                        java.util.Optional.empty()));

        // AnimationFormPatch validation & Builder
        assertThrows(
                IllegalArgumentException.class,
                () -> AnimationFormPatch.builder().build());
        assertThrows(IllegalArgumentException.class, () -> AnimationFormPatch.ofPoints(List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> AnimationFormPatch.builder().artPathPoints(List.of()).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> AnimationFormPatch.builder().drawOrder(1001).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> AnimationFormPatch.builder().opacity(-0.01f).build());

        final AnimationFormPatch fullPatch = AnimationFormPatch.builder()
                .points(List.of(p0))
                .drawOrder(420)
                .opacity(0.6f)
                .multiplyColor(mul)
                .screenColor(scr)
                .rotation(rot)
                .artPathPoints(List.of(ap0))
                .build();
        assertEquals(java.util.Optional.of(List.of(p0)), fullPatch.points());
        assertEquals(java.util.Optional.of(420), fullPatch.drawOrder());
        assertEquals(java.util.Optional.of(0.6f), fullPatch.opacity());
        assertEquals(java.util.Optional.of(mul), fullPatch.multiplyColor());
        assertEquals(java.util.Optional.of(scr), fullPatch.screenColor());
        assertEquals(java.util.Optional.of(rot), fullPatch.rotation());
        assertEquals(java.util.Optional.of(List.of(ap0)), fullPatch.artPathPoints());

        // AnimationFormKeyframe 2-arg, 3-arg, and 5-arg constructors
        final AnimationFormKeyframe kf2 = new AnimationFormKeyframe(5, List.of(p0));
        assertEquals(java.util.Optional.empty(), kf2.targetState());
        assertEquals(java.util.Optional.empty(), kf2.originalState());

        final AnimationFormKeyframe kf3 = new AnimationFormKeyframe(5, List.of(p0), List.of(p0));
        assertEquals(java.util.Optional.empty(), kf3.targetState());
        assertEquals(java.util.Optional.empty(), kf3.originalState());

        final AnimationFormKeyframe kf5 = new AnimationFormKeyframe(
                5, List.of(p0), List.of(p0), java.util.Optional.of(state), java.util.Optional.of(pointsOnly));
        assertEquals(java.util.Optional.of(state), kf5.targetState());
        assertEquals(java.util.Optional.of(pointsOnly), kf5.originalState());
    }

    @Test
    void formAnimationDefaultMethodsDelegatePointsOnlyAndRejectNonVertexChannels() {
        final List<AnimationFormPoint> p0 = List.of(new AnimationFormPoint(4.0, 5.0));
        final List<List<AnimationFormPoint>> recorded = new ArrayList<>();
        final AnimationFormAnimation legacyImpl = new AnimationFormAnimation() {
            @Override
            public List<AnimationFormObjectTrack> tracks() {
                return List.of();
            }

            @Override
            public void updateKeyframePoints(
                    final String objectGuid,
                    final AnimationFormScope scope,
                    final int frame,
                    final List<AnimationFormPoint> points) {
                recorded.add(points);
            }

            @Override
            public java.util.Optional<List<AnimationFormPoint>> interpolatedForm(
                    final String objectGuid, final AnimationFormScope scope, final int frame) {
                return java.util.Optional.of(p0);
            }
        };

        legacyImpl.updateKeyframe("guid-1", AnimationFormScope.GLOBAL, 10, AnimationFormPatch.ofPoints(p0));
        assertEquals(1, recorded.size());
        assertEquals(p0, recorded.get(0));

        assertThrows(
                UnsupportedOperationException.class,
                () -> legacyImpl.updateKeyframe(
                        "guid-1",
                        AnimationFormScope.GLOBAL,
                        10,
                        AnimationFormPatch.builder().opacity(0.5f).build()));

        final AnimationFormState interp = legacyImpl
                .interpolatedFormState("guid-1", AnimationFormScope.GLOBAL, 10)
                .orElseThrow();
        assertEquals(AnimationFormState.ofPoints(p0), interp);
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
