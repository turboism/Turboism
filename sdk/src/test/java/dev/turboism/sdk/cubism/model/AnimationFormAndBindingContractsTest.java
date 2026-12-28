package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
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
    void formStateAndPatchValidateRangesAndDefensiveCopies() {
        final List<AnimationFormPoint> mutablePoints = new ArrayList<>(List.of(new AnimationFormPoint(1.0, 2.0)));
        final List<ArtPathPoint> mutableArtPathPoints = new ArrayList<>(List.of(new ArtPathPoint(
                Optional.of("pt-1"), new Point2(3.0f, 4.0f), 2.5f, 0.75f, new Color(0.2f, 0.4f, 0.6f, 0.8f), true)));
        final Color mul = new Color(0.9f, 0.8f, 0.7f, 1.0f);
        final Color scr = new Color(0.1f, 0.2f, 0.3f, 0.5f);
        final RotationDeformerForm rot = new RotationDeformerForm(15.0f, 10.0f, -5.0f, 1.25f, true, false);

        final AnimationFormState state = new AnimationFormState(
                mutablePoints,
                Optional.of(500),
                Optional.of(0.8f),
                Optional.of(mul),
                Optional.of(scr),
                Optional.of(rot),
                Optional.of(mutableArtPathPoints));
        mutablePoints.clear();
        mutableArtPathPoints.clear();
        assertEquals(1, state.points().size());
        assertEquals(Optional.of(500), state.drawOrder());
        assertEquals(Optional.of(0.8f), state.opacity());
        assertEquals(Optional.of(mul), state.multiplyColor());
        assertEquals(Optional.of(scr), state.screenColor());
        assertEquals(Optional.of(rot), state.rotation());
        assertEquals(1, state.artPathPoints().orElseThrow().size());

        final AnimationFormState pointsOnly = AnimationFormState.ofPoints(List.of(new AnimationFormPoint(0.0, 1.0)));
        assertEquals(1, pointsOnly.points().size());
        assertTrue(pointsOnly.drawOrder().isEmpty());
        assertTrue(pointsOnly.opacity().isEmpty());
        assertTrue(pointsOnly.multiplyColor().isEmpty());
        assertTrue(pointsOnly.screenColor().isEmpty());
        assertTrue(pointsOnly.rotation().isEmpty());
        assertTrue(pointsOnly.artPathPoints().isEmpty());

        // Range validation on AnimationFormState
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.of(-1),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.of(1001),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.empty(),
                        Optional.of(-0.01f),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.empty(),
                        Optional.of(1.01f),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.empty(),
                        Optional.of(Float.NaN),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new Color(1.5f, 0.0f, 0.0f, 1.0f)),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationFormState(
                        List.of(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new Color(0.0f, -0.1f, 0.0f, 1.0f)),
                        Optional.empty(),
                        Optional.empty()));

        // AnimationFormPatch validation and builder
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
                () -> AnimationFormPatch.builder().opacity(1.5f).build());

        final AnimationFormPatch patch = AnimationFormPatch.builder()
                .points(List.of(new AnimationFormPoint(2.0, 3.0)))
                .drawOrder(250)
                .opacity(0.6f)
                .multiplyColor(mul)
                .screenColor(scr)
                .rotation(rot)
                .artPathPoints(List.of(ArtPathPoint.of(1.0f, 2.0f)))
                .build();
        assertEquals(Optional.of(250), patch.drawOrder());
        assertEquals(Optional.of(0.6f), patch.opacity());
        assertEquals(Optional.of(mul), patch.multiplyColor());
        assertEquals(Optional.of(scr), patch.screenColor());
        assertEquals(Optional.of(rot), patch.rotation());
        assertEquals(1, patch.points().orElseThrow().size());
        assertEquals(1, patch.artPathPoints().orElseThrow().size());

        // AnimationFormKeyframe 2-arg, 3-arg, and 5-arg constructors
        final AnimationFormKeyframe kf2 = new AnimationFormKeyframe(5, List.of(new AnimationFormPoint(1.0, 2.0)));
        assertTrue(kf2.targetState().isEmpty());
        assertTrue(kf2.originalState().isEmpty());

        final AnimationFormKeyframe kf3 = new AnimationFormKeyframe(
                5, List.of(new AnimationFormPoint(1.0, 2.0)), List.of(new AnimationFormPoint(0.0, 0.0)));
        assertTrue(kf3.targetState().isEmpty());
        assertTrue(kf3.originalState().isEmpty());

        final AnimationFormKeyframe kf5 = new AnimationFormKeyframe(
                5,
                List.of(new AnimationFormPoint(1.0, 2.0)),
                List.of(new AnimationFormPoint(0.0, 0.0)),
                Optional.of(state),
                Optional.of(pointsOnly));
        assertEquals(Optional.of(state), kf5.targetState());
        assertEquals(Optional.of(pointsOnly), kf5.originalState());
    }

    @Test
    void formAnimationDefaultMethodsDelegatePointsOnlyAndWrapInterpolatedForm() {
        final AtomicReference<List<AnimationFormPoint>> updatedPoints = new AtomicReference<>();
        final List<AnimationFormPoint> expectedInterp = List.of(new AnimationFormPoint(4.0, 5.0));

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
                updatedPoints.set(points);
            }

            @Override
            public Optional<List<AnimationFormPoint>> interpolatedForm(
                    final String objectGuid, final AnimationFormScope scope, final int frame) {
                return Optional.of(expectedInterp);
            }
        };

        // Points-only patch delegates to updateKeyframePoints
        final List<AnimationFormPoint> newPoints = List.of(new AnimationFormPoint(9.0, 10.0));
        legacyImpl.updateKeyframe("guid-1", AnimationFormScope.LOCAL, 10, AnimationFormPatch.ofPoints(newPoints));
        assertEquals(newPoints, updatedPoints.get());

        // Non-vertex patch throws UnsupportedOperationException on legacy implementations
        assertThrows(
                UnsupportedOperationException.class,
                () -> legacyImpl.updateKeyframe(
                        "guid-1",
                        AnimationFormScope.LOCAL,
                        10,
                        AnimationFormPatch.builder().opacity(0.5f).build()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> legacyImpl.updateKeyframe(
                        "guid-1",
                        AnimationFormScope.LOCAL,
                        10,
                        AnimationFormPatch.builder()
                                .points(newPoints)
                                .drawOrder(400)
                                .build()));

        // interpolatedFormState falls back to wrapping interpolatedForm
        final AnimationFormState interpState = legacyImpl
                .interpolatedFormState("guid-1", AnimationFormScope.LOCAL, 5)
                .orElseThrow();
        assertEquals(expectedInterp, interpState.points());
        assertFalse(interpState.opacity().isPresent());
        assertFalse(interpState.drawOrder().isPresent());
    }

    @Test
    void formAnimationReadObjectSnapshotsDefaultDelegatesAndFilters() {
        final AnimationFormKeyframe kf = new AnimationFormKeyframe(
                10, List.of(new AnimationFormPoint(1.0, 2.0)), List.of(new AnimationFormPoint(0.0, 0.0)));
        final AnimationFormObjectTrack globalTrack =
                new AnimationFormObjectTrack("guid-global", "MeshGlobal", AnimationFormScope.GLOBAL, List.of(kf));
        final AnimationFormObjectTrack localTrack =
                new AnimationFormObjectTrack("guid-local", "MeshLocal", AnimationFormScope.LOCAL, List.of(kf));
        final AnimationFormState sampledState = AnimationFormState.ofPoints(List.of(new AnimationFormPoint(0.5, 1.0)));

        final List<String> calls = new ArrayList<>();
        final AnimationFormAnimation formAnim = new AnimationFormAnimation() {
            @Override
            public List<AnimationFormObjectTrack> tracks() {
                calls.add("tracks");
                return List.of(globalTrack, localTrack);
            }

            @Override
            public Optional<List<AnimationFormPoint>> interpolatedForm(
                    final String objectGuid, final AnimationFormScope scope, final int frame) {
                calls.add("interpolatedForm:" + objectGuid);
                throw new AssertionError("readObjectSnapshots must not call interpolatedForm directly");
            }

            @Override
            public Optional<AnimationFormState> interpolatedFormState(
                    final String objectGuid, final AnimationFormScope scope, final int frame) {
                calls.add("interpolatedFormState:" + objectGuid + ":" + scope + ":" + frame);
                return Optional.of(sampledState);
            }
        };

        final List<AnimationFormObjectSnapshot> allWithSample =
                formAnim.readObjectSnapshots(Optional.empty(), Optional.empty(), Optional.of(5));
        assertEquals(2, allWithSample.size());
        assertEquals(globalTrack, allWithSample.get(0).track());
        assertTrue(allWithSample.get(0).timeRemappingAttribute().isEmpty());
        assertEquals(Optional.of(sampledState), allWithSample.get(0).interpolatedFormState());
        assertEquals(localTrack, allWithSample.get(1).track());
        assertEquals(Optional.of(sampledState), allWithSample.get(1).interpolatedFormState());
        assertTrue(calls.contains("interpolatedFormState:guid-global:GLOBAL:5"));
        assertTrue(calls.contains("interpolatedFormState:guid-local:LOCAL:5"));
        assertFalse(calls.stream().anyMatch(c -> c.startsWith("interpolatedForm:")));

        calls.clear();
        final List<AnimationFormObjectSnapshot> filtered = formAnim.readObjectSnapshots(
                Optional.of(AnimationFormScope.LOCAL), Optional.of("guid-local"), Optional.empty());
        assertEquals(1, filtered.size());
        assertEquals(localTrack, filtered.get(0).track());
        assertTrue(filtered.get(0).interpolatedFormState().isEmpty());
        assertFalse(calls.stream().anyMatch(c -> c.startsWith("interpolatedFormState:")));

        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.readObjectSnapshots(Optional.empty(), Optional.of("  "), Optional.empty()));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationFormObjectSnapshot(null, Optional.empty(), Optional.empty()));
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
