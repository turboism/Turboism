package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkLabelSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsResult;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CreateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.DeleteBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.ReorderBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.SceneBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.TrackBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.TrackCopyDiagnostic;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.UpdateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;

class McpAnimationBookmarkToolsTest {

    @Test
    void registersBookmarkToolsAcrossAll21ReviewedVersionsWithVerifiedUndo() {
        final var fixture = new BookmarkFixture();
        final McpRegisteredTool readTool = fixture.catalog.registration(McpAnimationDomain.BOOKMARK_READ);
        final McpRegisteredTool writeTool = fixture.catalog.registration(McpAnimationDomain.BOOKMARK_WRITE);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpExecutionAffinity.UI_THREAD, readTool.affinity());
        assertTrue(readTool.transactionEligible());
        assertEquals(21, readTool.versionSupport().supportedVersions().size());

        assertEquals(McpOperationEffect.UNDOABLE_WRITE, writeTool.effect());
        assertEquals(McpExecutionAffinity.UI_THREAD, writeTool.affinity());
        assertTrue(writeTool.transactionEligible());
        assertEquals(21, writeTool.versionSupport().supportedVersions().size());
        assertEquals(
                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                writeTool.versionSupport().operations().get(0).undoVerification());
    }

    @Test
    void executesBookmarkReadCrudOrderingCopyAndIdempotentReplay() {
        final var fixture = new BookmarkFixture();

        // 1. Read all scenes
        final var all = fixture.call(McpAnimationDomain.BOOKMARK_READ, Map.of());
        assertEquals(true, all.get("ok"));
        assertEquals("scenes", all.get("scope"));
        assertEquals(1, ((List<?>) all.get("scenes")).size());

        // 2. Create label
        final var created = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-create-1",
                        "action",
                        "create_label",
                        "sceneGuid",
                        "scene-1",
                        "trackGuid",
                        "track-model",
                        "title",
                        "Face",
                        "parameterIds",
                        List.of("ParamAngleX", "ParamEyeLOpen"),
                        "trackPosition",
                        Map.of("x", 10.5, "y", 20.0),
                        "lastWindowPosition",
                        Map.of("x", 300, "y", 400)));
        assertEquals(true, created.get("ok"));
        assertEquals(1, created.get("affectedCount"));
        final Map<?, ?> createdLabel = (Map<?, ?>) created.get("label");
        assertEquals("Face", createdLabel.get("title"));
        assertEquals(List.of("ParamAngleX", "ParamEyeLOpen"), createdLabel.get("parameterIds"));

        // Idempotent replay with same operationId does not re-create
        final var replay = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-create-1",
                        "action",
                        "create_label",
                        "sceneGuid",
                        "scene-1",
                        "trackGuid",
                        "track-model",
                        "title",
                        "Face",
                        "parameterIds",
                        List.of("ParamAngleX", "ParamEyeLOpen"),
                        "trackPosition",
                        Map.of("x", 10.5, "y", 20.0),
                        "lastWindowPosition",
                        Map.of("x", 300, "y", 400)));
        assertEquals(created, replay);
        assertEquals(1, fixture.createCalls);

        // 3. Read track scope
        final var trackRead = fixture.call(
                McpAnimationDomain.BOOKMARK_READ, Map.of("sceneGuid", "scene-1", "trackGuid", "track-model"));
        assertEquals(true, trackRead.get("ok"));
        assertEquals("track", trackRead.get("scope"));
        assertEquals(1, ((List<?>) ((Map<?, ?>) trackRead.get("track")).get("labels")).size());

        // 4. Update label
        final var updated = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-update-1",
                        "action",
                        "update_label",
                        "trackGuid",
                        "track-model",
                        "labelIndex",
                        0,
                        "title",
                        "FaceUpdated"));
        assertEquals(true, updated.get("ok"));
        assertEquals("FaceUpdated", ((Map<?, ?>) updated.get("label")).get("title"));

        // 5. Headless cross-track copy
        final var copied = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-copy-1",
                        "action",
                        "copy_labels",
                        "sceneGuid",
                        "scene-1",
                        "sourceTrackGuid",
                        "track-model",
                        "targetTrackGuids",
                        List.of("track-moc3"),
                        "conflictPolicy",
                        "SKIP_DUPLICATE_PARAMS",
                        "missingParameterPolicy",
                        "FILTER_MISSING"));
        assertEquals(true, copied.get("ok"));
        assertEquals(1, copied.get("affectedCount"));
        final Map<?, ?> copyResult = (Map<?, ?>) copied.get("copyResult");
        assertNotNull(copyResult);
        assertEquals("track-model", copyResult.get("sourceTrackGuid"));
        assertEquals(1, ((List<?>) copyResult.get("targetResults")).size());

        // 6. Track carrier ops & delete
        final var reorderedTrack = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-reorder-track",
                        "action",
                        "reorder_track",
                        "trackGuid",
                        "track-moc3",
                        "beforeTrackGuid",
                        "track-model"));
        assertEquals(true, reorderedTrack.get("ok"));

        final var deleted = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-delete-1",
                        "action",
                        "delete_label",
                        "trackGuid",
                        "track-model",
                        "labelIndex",
                        0));
        assertEquals(true, deleted.get("ok"));
    }

    @Test
    void labelCopyDialogCommandsStayFailClosedWithBookmarkServiceAlternativeGuidance() {
        final var registry = McpParameterizedCommandRegistry.defaultRegistry();
        for (final EditorParameterizedCommand cmd : List.of(
                EditorParameterizedCommand.SHOW_LABEL_COPY_DIALOG,
                EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG)) {
            assertTrue(
                    registry.contracts().stream().noneMatch(c -> c.command() == cmd),
                    cmd + " must remain excluded from executable parameterized contracts");
            final var entry = McpParameterizedCommandRegistry.NON_HEADLESS_UI_COMMANDS.stream()
                    .filter(e -> e.command() == cmd)
                    .findFirst()
                    .orElseThrow();
            assertEquals("PURE_UI_DIALOG", entry.category());
            assertTrue(
                    entry.alternative().contains("AnimationParameterBookmarkService#copyLabels"),
                    "Expected SDK alternative in: " + entry.alternative());
            assertTrue(
                    entry.alternative().contains("turboism.animation.bookmark.write"),
                    "Expected MCP alternative in: " + entry.alternative());
            assertFalse(entry.alternative().contains("None"));
        }
    }

    private static final class BookmarkFixture {
        final List<String> carrierOrder = new ArrayList<>(List.of("track-model", "track-moc3"));
        final Map<String, List<BookmarkLabelSnapshot>> labelsByTrack = new LinkedHashMap<>();
        final McpToolCatalog catalog;
        int createCalls;

        BookmarkFixture() {
            labelsByTrack.put("track-model", new ArrayList<>());
            labelsByTrack.put("track-moc3", new ArrayList<>());
            final AnimationParameterBookmarkService service = new AnimationParameterBookmarkService() {
                @Override
                public List<SceneBookmarksSnapshot> listScenes() {
                    return List.of(snapshotScene());
                }

                @Override
                public SceneBookmarksSnapshot inspectScene(final String sceneGuid) {
                    return snapshotScene();
                }

                @Override
                public TrackBookmarksSnapshot inspectTrack(final String sceneGuid, final String trackGuid) {
                    return snapshotTrack(trackGuid);
                }

                @Override
                public BookmarkLabelSnapshot createLabel(final CreateBookmarkLabelRequest req) {
                    createCalls++;
                    final List<BookmarkLabelSnapshot> list = requireTrack(req.trackGuid());
                    final var created = new BookmarkLabelSnapshot(
                            list.size(),
                            req.title(),
                            req.trackGuid(),
                            req.parameterIds(),
                            req.trackPosition(),
                            req.canvasPosition(),
                            req.viewPosition(),
                            req.lastWindowPosition());
                    list.add(created);
                    return created;
                }

                @Override
                public BookmarkLabelSnapshot updateLabel(final UpdateBookmarkLabelRequest req) {
                    final List<BookmarkLabelSnapshot> list = requireTrack(req.trackGuid());
                    final var prev = list.get(req.labelIndex());
                    final var updated = new BookmarkLabelSnapshot(
                            req.labelIndex(),
                            req.title() != null ? req.title() : prev.title(),
                            prev.ownerTrackGuid(),
                            req.parameterIds() != null ? req.parameterIds() : prev.parameterIds(),
                            req.trackPosition() != null ? req.trackPosition() : prev.trackPosition(),
                            req.canvasPosition() != null ? req.canvasPosition() : prev.canvasPosition(),
                            req.viewPosition() != null ? req.viewPosition() : prev.viewPosition(),
                            req.lastWindowPosition() != null ? req.lastWindowPosition() : prev.lastWindowPosition());
                    list.set(req.labelIndex(), updated);
                    return updated;
                }

                @Override
                public SceneBookmarksSnapshot deleteLabel(final DeleteBookmarkLabelRequest req) {
                    requireTrack(req.trackGuid()).remove(req.labelIndex());
                    return snapshotScene();
                }

                @Override
                public SceneBookmarksSnapshot addCarrierTrack(
                        final String sceneGuid, final String trackGuid, final Integer insertIndex) {
                    if (!carrierOrder.contains(trackGuid)) {
                        if (insertIndex == null) carrierOrder.add(trackGuid);
                        else carrierOrder.add(insertIndex, trackGuid);
                    }
                    return snapshotScene();
                }

                @Override
                public SceneBookmarksSnapshot removeCarrierTrack(final String sceneGuid, final String trackGuid) {
                    carrierOrder.remove(trackGuid);
                    requireTrack(trackGuid).clear();
                    return snapshotScene();
                }

                @Override
                public SceneBookmarksSnapshot reorderCarrierTrack(
                        final String sceneGuid, final String trackGuid, final String beforeTrackGuid) {
                    carrierOrder.remove(trackGuid);
                    final int idx =
                            beforeTrackGuid == null ? carrierOrder.size() : carrierOrder.indexOf(beforeTrackGuid);
                    carrierOrder.add(Math.max(0, idx), trackGuid);
                    return snapshotScene();
                }

                @Override
                public TrackBookmarksSnapshot reorderLabel(final ReorderBookmarkLabelRequest req) {
                    final List<BookmarkLabelSnapshot> list = requireTrack(req.trackGuid());
                    final var moved = list.remove(req.labelIndex());
                    final int idx = req.beforeLabelIndex() == null ? list.size() : req.beforeLabelIndex();
                    list.add(Math.min(idx, list.size()), moved);
                    return snapshotTrack(req.trackGuid());
                }

                @Override
                public CopyBookmarkLabelsResult copyLabels(final CopyBookmarkLabelsRequest req) {
                    final List<BookmarkLabelSnapshot> src = requireTrack(req.sourceTrackGuid());
                    final List<TrackCopyDiagnostic> diags = new ArrayList<>();
                    for (final String dstGuid : req.targetTrackGuids()) {
                        final List<BookmarkLabelSnapshot> dst = requireTrack(dstGuid);
                        final List<BookmarkLabelSnapshot> copied = new ArrayList<>();
                        for (final BookmarkLabelSnapshot l : src) {
                            final var clone = new BookmarkLabelSnapshot(
                                    dst.size(),
                                    l.title(),
                                    dstGuid,
                                    l.parameterIds(),
                                    l.trackPosition(),
                                    l.canvasPosition(),
                                    l.viewPosition(),
                                    l.lastWindowPosition());
                            dst.add(clone);
                            copied.add(clone);
                        }
                        diags.add(new TrackCopyDiagnostic(dstGuid, copied.size(), 0, 0, List.of(), copied));
                    }
                    return new CopyBookmarkLabelsResult("scene-1", req.sourceTrackGuid(), diags, snapshotScene());
                }
            };

            final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("animationParameterBookmarks".equals(method.getName())) {
                            return service;
                        }
                        throw new UnsupportedOperationException("Unexpected facade call: " + method.getName());
                    });

            final UiScheduler directUi = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    work.run();
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    work.run();
                    return () -> {};
                }
            };
            this.catalog = new McpAnimationDomain(facade, new McpExecutionBridge(directUi)).tools();
        }

        private List<BookmarkLabelSnapshot> requireTrack(final String guid) {
            final List<BookmarkLabelSnapshot> list = labelsByTrack.get(guid);
            if (list == null) {
                throw new NoSuchElementException("Unknown track: " + guid);
            }
            return list;
        }

        private TrackBookmarksSnapshot snapshotTrack(final String guid) {
            final String kind = "track-moc3".equals(guid) ? "MOC3" : "LIVE2D_MODEL";
            return new TrackBookmarksSnapshot(guid, guid, kind, List.copyOf(requireTrack(guid)));
        }

        private SceneBookmarksSnapshot snapshotScene() {
            final List<TrackBookmarksSnapshot> tracks =
                    List.of(snapshotTrack("track-model"), snapshotTrack("track-moc3"));
            final List<BookmarkLabelSnapshot> all = new ArrayList<>();
            for (final String guid : carrierOrder) {
                all.addAll(requireTrack(guid));
            }
            return new SceneBookmarksSnapshot("scene-1", "Scene 1", List.copyOf(carrierOrder), tracks, all);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String toolName, final Map<String, Object> args) {
            return McpRequestRegistry.inSession("test-session", () -> {
                final Map<String, Object> envelope = catalog.call(toolName, new LinkedHashMap<>(args));
                final Map<String, Object> structured = (Map<String, Object>) envelope.get("structuredContent");
                return structured != null ? structured : envelope;
            });
        }
    }
}
