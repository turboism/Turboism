package dev.turboism.sdk.cubism.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyTarget;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCreateRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkPosition;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class AnimationParameterBookmarkServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndCubismFacadeDefaultsToUnavailable() {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final AnimationParameterBookmarkService service = facade.animationParameterBookmarks();

        final IllegalStateException scene = assertThrows(IllegalStateException.class, service::scene);
        assertTrue(
                scene.getMessage().contains("Animator parameter bookmark service is unavailable"), scene.getMessage());
        assertTrue(scene.getMessage().contains("scene"), scene.getMessage());
        assertThrows(IllegalStateException.class, () -> service.renameLabel("", "track", 0, "title"));
        assertThrows(IllegalStateException.class, () -> service.deleteLabel("", "track", 0));
        assertThrows(
                IllegalStateException.class,
                () -> service.createLabel(new ParameterBookmarkCreateRequest("", "track", "Face", List.of(), null)));
        assertThrows(
                IllegalStateException.class,
                () -> service.copyLabels(
                        new ParameterBookmarkCopyRequest("", "source", List.of("target"), List.of(), null)));
    }

    @Test
    void snapshotDefensivelyCopiesParameterIdsAndDefaultsCoordinates() {
        final List<ParameterId> paramIds = new ArrayList<>(List.of(new ParameterId("ParamAngleX")));
        final ParameterBookmarkSnapshot snapshot = new ParameterBookmarkSnapshot(
                0, "Face", paramIds, new ParameterBookmarkPosition(null, null, null, 3, 4));
        paramIds.clear();

        assertEquals(1, snapshot.paramIds().size());
        assertThrows(
                UnsupportedOperationException.class, () -> snapshot.paramIds().clear());
        assertEquals(new Point2(0F, 0F), snapshot.position().trackPosition());
        assertEquals(3, snapshot.position().windowX());
        assertEquals(4, snapshot.position().windowY());
    }

    @Test
    void recordsRejectNegativeIndicesAndDefaultCollections() {
        assertThrows(IllegalArgumentException.class, () -> new ParameterBookmarkSnapshot(-1, "Face", List.of(), null));
        final ParameterBookmarkSceneSnapshot scene = new ParameterBookmarkSceneSnapshot(null, null, null, null);
        assertEquals("", scene.sceneName());
        assertEquals(List.of(), scene.tracks());
        assertThrows(UnsupportedOperationException.class, () -> scene.tracks().clear());
        final ParameterBookmarkCopyResult result = new ParameterBookmarkCopyResult(2, 1, null);
        assertEquals(List.of(), result.targets());
        final ParameterBookmarkCopyTarget target = new ParameterBookmarkCopyTarget("track", null, null, null);
        assertEquals(List.of(), target.copiedTitles());
        assertEquals(List.of(), target.missingParameters());
    }

    @Test
    void copyRequestDefaultsTheConflictPolicyAndCopiesTargets() {
        final List<String> targets = new ArrayList<>(List.of("track-a"));
        final ParameterBookmarkCopyRequest request =
                new ParameterBookmarkCopyRequest("", "source", targets, null, null);
        targets.clear();

        assertEquals(List.of("track-a"), request.targetTrackGuids());
        assertEquals(List.of(), request.labelIndices());
        assertEquals(ParameterBookmarkConflictPolicy.SKIP_DUPLICATE_PARAMETERS, request.conflictPolicy());
        assertEquals(3, ParameterBookmarkConflictPolicy.values().length);
    }
}
