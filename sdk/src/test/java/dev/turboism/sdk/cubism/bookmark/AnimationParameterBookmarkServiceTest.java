package dev.turboism.sdk.cubism.bookmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkLabelSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkPosition;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkWindowPosition;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsResult;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyConflictPolicy;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CreateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.DeleteBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.MissingParameterPolicy;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.ReorderBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.SceneBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.TrackBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.TrackCopyDiagnostic;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.UpdateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnimationParameterBookmarkServiceTest {

    @Test
    void bookmarkPositionRejectsNonFiniteCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> new BookmarkPosition(Float.NaN, 0f));
        assertThrows(IllegalArgumentException.class, () -> new BookmarkPosition(0f, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new BookmarkPosition(Float.NEGATIVE_INFINITY, 1f));
        final var valid = new BookmarkPosition(1.5f, -2.25f);
        assertEquals(1.5f, valid.x());
        assertEquals(-2.25f, valid.y());
    }

    @Test
    void snapshotsDefensivelyCopyListsAndValidateFields() {
        final List<ParameterId> mutableParams = new ArrayList<>();
        mutableParams.add(new ParameterId("ParamAngleX"));
        final var label = new BookmarkLabelSnapshot(
                0,
                "Head",
                "track-1",
                mutableParams,
                new BookmarkPosition(1f, 2f),
                new BookmarkPosition(3f, 4f),
                new BookmarkPosition(0.5f, 0.5f),
                new BookmarkWindowPosition(100, 200));
        mutableParams.add(new ParameterId("ParamAngleY"));
        assertEquals(1, label.parameterIds().size());
        assertThrows(
                UnsupportedOperationException.class, () -> label.parameterIds().add(new ParameterId("ParamEyeLOpen")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BookmarkLabelSnapshot(-1, "Bad", "track-1", List.of(), null, null, null, null));

        final var track = new TrackBookmarksSnapshot("track-1", "Hero", "LIVE2D_MODEL", List.of(label));
        final var scene =
                new SceneBookmarksSnapshot("scene-1", "Scene 1", List.of("track-1"), List.of(track), List.of(label));
        assertEquals("scene-1", scene.sceneGuid());
        assertEquals(1, scene.tracks().size());
        assertEquals(1, scene.allLabels().size());
    }

    @Test
    void requestsValidateRequiredFieldsAndDefaultPolicies() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new CreateBookmarkLabelRequest(null, " ", "Title", List.of(), null, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CreateBookmarkLabelRequest(null, "track-1", " ", List.of(), null, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new UpdateBookmarkLabelRequest(null, "track-1", -1, "Ok", null, null, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new UpdateBookmarkLabelRequest(null, "track-1", 0, "  ", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new DeleteBookmarkLabelRequest(null, "track-1", -1));
        assertThrows(IllegalArgumentException.class, () -> new ReorderBookmarkLabelRequest(null, "track-1", 0, -1));

        final var copyReq = new CopyBookmarkLabelsRequest(null, "src", List.of("dst"), null, null, null, null);
        assertEquals(CopyConflictPolicy.SKIP_DUPLICATE_PARAMS, copyReq.conflictPolicy());
        assertEquals(MissingParameterPolicy.FILTER_MISSING, copyReq.missingParameterPolicy());
        assertTrue(copyReq.labelIndices().isEmpty());
        assertTrue(copyReq.labelTitles().isEmpty());

        assertThrows(
                IllegalArgumentException.class,
                () -> new CopyBookmarkLabelsRequest(null, "src", List.of(), null, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CopyBookmarkLabelsRequest(null, "src", List.of("dst"), List.of(-1), null, null, null));

        final var diag = new TrackCopyDiagnostic("dst", 1, 0, 0, List.of(), List.of());
        final var emptyScene = new SceneBookmarksSnapshot("s", "S", List.of(), List.of(), List.of());
        final var result = new CopyBookmarkLabelsResult("s", "src", List.of(diag), emptyScene);
        assertNotNull(result.updatedScene());
    }

    @Test
    void unavailableSentinelFailsClosedOnAllMethods() {
        final var service = AnimationParameterBookmarkService.unavailable();
        assertThrows(IllegalStateException.class, service::listScenes);
        assertThrows(IllegalStateException.class, () -> service.inspectScene(null));
        assertThrows(IllegalStateException.class, () -> service.inspectTrack(null, "t1"));
        assertThrows(
                IllegalStateException.class,
                () -> service.createLabel(
                        new CreateBookmarkLabelRequest(null, "t1", "Head", List.of(), null, null, null, null)));
        assertThrows(
                IllegalStateException.class,
                () -> service.updateLabel(
                        new UpdateBookmarkLabelRequest(null, "t1", 0, "Head", null, null, null, null, null)));
        assertThrows(
                IllegalStateException.class, () -> service.deleteLabel(new DeleteBookmarkLabelRequest(null, "t1", 0)));
        assertThrows(IllegalStateException.class, () -> service.addCarrierTrack(null, "t1", null));
        assertThrows(IllegalStateException.class, () -> service.removeCarrierTrack(null, "t1"));
        assertThrows(IllegalStateException.class, () -> service.reorderCarrierTrack(null, "t1", null));
        assertThrows(
                IllegalStateException.class,
                () -> service.reorderLabel(new ReorderBookmarkLabelRequest(null, "t1", 0, null)));
        assertThrows(
                IllegalStateException.class,
                () -> service.copyLabels(
                        new CopyBookmarkLabelsRequest(null, "t1", List.of("t2"), null, null, null, null)));
    }
}
