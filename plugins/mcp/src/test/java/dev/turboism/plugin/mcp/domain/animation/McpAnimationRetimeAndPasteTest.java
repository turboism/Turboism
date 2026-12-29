package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link McpAnimationDomain#SELECTION_RETIME} and {@link McpAnimationDomain#KEYFRAME_PASTE}
 * dry-run previews, write execution with {@code McpWriteResults} idempotency, conflict detection,
 * and structured {@code PREFLIGHT_FAILED} diagnostics.
 */
class McpAnimationRetimeAndPasteTest {

    @Test
    @SuppressWarnings("unchecked")
    void selectionRetimeSupportsDryRunCommitIdempotentReplayConflictAndPreflightFailure() {
        final Fixture fixture = new Fixture();

        // 1. Dry-run valid preview (no write invoked, no operationId required)
        final Map<String, Object> dryRun = fixture.call(
                McpAnimationDomain.SELECTION_RETIME,
                Map.of(
                        "sceneGuid",
                        "scene-1",
                        "selectedKeyframesByAttributeGuid",
                        Map.of("attr-1", List.of(10, 20)),
                        "selectedMarkerFrames",
                        List.of(10),
                        "fixedEnd",
                        "EARLIEST",
                        "scaleFactor",
                        2.0,
                        "dryRun",
                        true));
        assertEquals(true, dryRun.get("ok"), "retime dryRun=" + dryRun);
        assertEquals(true, dryRun.get("dryRun"));
        assertEquals(true, dryRun.get("valid"));
        assertEquals(10, dryRun.get("anchorFrame"));
        assertEquals(2.0, dryRun.get("scaleFactor"));
        assertEquals(0, fixture.retimeWriteCalls);
        assertEquals(1, fixture.retimePlanCalls);

        // 2. Commit with dryRun=false
        final Map<String, Object> commitArgs = Map.of(
                "operationId",
                "op-retime-1",
                "sceneGuid",
                "scene-1",
                "selectedKeyframesByAttributeGuid",
                Map.of("attr-1", List.of(10, 20)),
                "selectedMarkerFrames",
                List.of(10),
                "fixedEnd",
                "EARLIEST",
                "scaleFactor",
                2.0,
                "dryRun",
                false);
        final Map<String, Object> commit = fixture.call(McpAnimationDomain.SELECTION_RETIME, commitArgs);
        assertEquals(true, commit.get("ok"));
        assertEquals(false, commit.get("dryRun"));
        assertEquals("retimeSelection", commit.get("action"));
        assertEquals(1, commit.get("affectedAttributes"));
        assertEquals(2, commit.get("movedKeyframes"));
        assertEquals(1, fixture.retimeWriteCalls);

        // 3. Idempotent replay returns cached envelope without re-invoking host
        final Map<String, Object> replay = fixture.call(McpAnimationDomain.SELECTION_RETIME, commitArgs);
        assertEquals(commit, replay);
        assertEquals(1, fixture.retimeWriteCalls);

        // 4. Operation ID conflict on mutated arguments
        final Map<String, Object> conflict = fixture.call(
                McpAnimationDomain.SELECTION_RETIME,
                Map.of(
                        "operationId",
                        "op-retime-1",
                        "sceneGuid",
                        "scene-1",
                        "selectedKeyframesByAttributeGuid",
                        Map.of("attr-1", List.of(10, 20)),
                        "fixedEnd",
                        "LATEST",
                        "scaleFactor",
                        1.5,
                        "dryRun",
                        false));
        assertEquals("OPERATION_ID_CONFLICT", conflict.get("error"));

        // 5. Preflight failure surfaces structured issues
        fixture.failNextPreflight = true;
        final Map<String, Object> failed = fixture.call(
                McpAnimationDomain.SELECTION_RETIME,
                Map.of(
                        "operationId",
                        "op-retime-fail",
                        "sceneGuid",
                        "scene-1",
                        "selectedKeyframesByAttributeGuid",
                        Map.of("attr-1", List.of(10, 20)),
                        "fixedEnd",
                        "EARLIEST",
                        "scaleFactor",
                        2.0,
                        "dryRun",
                        false));
        assertEquals(false, failed.get("ok"));
        assertEquals("PREFLIGHT_FAILED", failed.get("error"));
        final List<Map<String, Object>> issues = (List<Map<String, Object>>) failed.get("issues");
        assertNotNull(issues);
        assertFalse(issues.isEmpty());
        assertEquals("KEYFRAME_COLLISION", issues.get(0).get("code"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void keyframePasteSupportsDryRunCommitIdempotentReplayAndPreflightFailure() {
        final Fixture fixture = new Fixture();

        final List<Map<String, Object>> entries = List.of(
                Map.of("trackGuid", "track-1", "parameterId", "ParamAngleX", "sourceFrame", 0, "value", 0.0),
                Map.of(
                        "trackGuid",
                        "track-1",
                        "parameterId",
                        "ParamAngleX",
                        "sourceFrame",
                        10,
                        "value",
                        15.0,
                        "incomingSegment",
                        Map.of("curveType", "BEZIER", "easingPreset", "CUBIC_IN_OUT")));

        // 1. Dry-run preview
        final Map<String, Object> dryRun = fixture.call(
                McpAnimationDomain.KEYFRAME_PASTE,
                Map.of(
                        "sceneGuid",
                        "scene-1",
                        "offsetFrame",
                        20,
                        "replaceExistingInRange",
                        false,
                        "missingParameterPolicy",
                        "AUTO_CREATE_OR_ACTIVATE",
                        "entries",
                        entries,
                        "dryRun",
                        true));
        assertEquals(true, dryRun.get("ok"), "paste dryRun=" + dryRun);
        assertEquals(true, dryRun.get("dryRun"));
        assertEquals(true, dryRun.get("valid"));
        assertEquals(20, dryRun.get("offsetFrame"));
        assertEquals(0, fixture.pasteWriteCalls);
        assertEquals(1, fixture.pastePlanCalls);

        // 2. Commit
        final Map<String, Object> commitArgs = Map.of(
                "operationId",
                "op-paste-1",
                "sceneGuid",
                "scene-1",
                "offsetFrame",
                20,
                "replaceExistingInRange",
                false,
                "missingParameterPolicy",
                "AUTO_CREATE_OR_ACTIVATE",
                "entries",
                entries,
                "dryRun",
                false);
        final Map<String, Object> commit = fixture.call(McpAnimationDomain.KEYFRAME_PASTE, commitArgs);
        assertEquals(true, commit.get("ok"));
        assertEquals(false, commit.get("dryRun"));
        assertEquals("pasteKeys", commit.get("action"));
        assertEquals(2, commit.get("writtenKeyframes"));
        assertEquals(1, commit.get("createdAttributes"));
        assertEquals(1, fixture.pasteWriteCalls);

        // 3. Idempotent replay
        final Map<String, Object> replay = fixture.call(McpAnimationDomain.KEYFRAME_PASTE, commitArgs);
        assertEquals(commit, replay);
        assertEquals(1, fixture.pasteWriteCalls);

        // 4. Preflight failure
        fixture.failNextPreflight = true;
        final Map<String, Object> failed = fixture.call(
                McpAnimationDomain.KEYFRAME_PASTE,
                Map.of(
                        "operationId",
                        "op-paste-fail",
                        "sceneGuid",
                        "scene-1",
                        "offsetFrame",
                        20,
                        "entries",
                        entries,
                        "dryRun",
                        false));
        assertEquals(false, failed.get("ok"));
        assertEquals("PREFLIGHT_FAILED", failed.get("error"));
        final List<Map<String, Object>> issues = (List<Map<String, Object>>) failed.get("issues");
        assertNotNull(issues);
        assertEquals("VALUE_OUT_OF_RANGE", issues.get(0).get("code"));

        // 5. Tool version support admits 5.0.00..5.3.05
        for (final String tool : List.of(McpAnimationDomain.SELECTION_RETIME, McpAnimationDomain.KEYFRAME_PASTE)) {
            final var support = fixture.catalog.registration(tool).versionSupport();
            assertTrue(support.supportedVersions().contains("5.0.00"), tool + " must admit 5.0.00");
            assertTrue(support.supportedVersions().contains("5.3.05"), tool + " must admit 5.3.05");
        }
    }

    private static final class Fixture {
        int retimePlanCalls;
        int retimeWriteCalls;
        int pastePlanCalls;
        int pasteWriteCalls;
        boolean failNextPreflight;
        final McpAnimationDomain domain;
        final McpToolCatalog catalog;

        Fixture() {
            final AnimationScene scene = (AnimationScene) Proxy.newProxyInstance(
                    AnimationScene.class.getClassLoader(),
                    new Class<?>[] {AnimationScene.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> "scene-1";
                        case "name" -> "Scene1";
                        case "planSelectionRetime" -> {
                            retimePlanCalls++;
                            final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) args[0];
                            yield new AnimationSelectionRetimePlan(
                                    10,
                                    req.scaleFactor(),
                                    req.fixedEnd(),
                                    List.of(),
                                    List.of(new AnimationSelectionRetimePlan.EventMove(10, 10, "m1")),
                                    List.of(),
                                    List.of());
                        }
                        case "retimeSelection" -> {
                            retimeWriteCalls++;
                            if (failNextPreflight) {
                                failNextPreflight = false;
                                throw new AnimationTimelineEditException(List.of(new AnimationTimelineEditIssue(
                                        AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                                        Optional.of("track-1"),
                                        Optional.of("attr-1"),
                                        OptionalInt.of(20),
                                        OptionalInt.of(30),
                                        "Collision at frame 30")));
                            }
                            final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) args[0];
                            yield new AnimationSelectionRetimeResult(
                                    10, req.scaleFactor(), AnimationRetimeAnchor.EARLIEST, 1, 2, 1, 0);
                        }
                        case "planBezierKeyPaste" -> {
                            pastePlanCalls++;
                            final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) args[0];
                            yield new AnimationBezierKeyPastePlan(req.offsetFrame(), List.of(), List.of(), List.of());
                        }
                        case "pasteKeysWithCurves" -> {
                            pasteWriteCalls++;
                            if (failNextPreflight) {
                                failNextPreflight = false;
                                throw new AnimationTimelineEditException(List.of(new AnimationTimelineEditIssue(
                                        AnimationTimelineEditIssue.EditIssueCode.VALUE_OUT_OF_RANGE,
                                        Optional.of("track-1"),
                                        Optional.empty(),
                                        OptionalInt.of(0),
                                        OptionalInt.of(20),
                                        "Value exceeds parameter range")));
                            }
                            final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) args[0];
                            yield new AnimationBezierKeyPasteResult(req.offsetFrame(), 1, 2, 1, 0, List.of());
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final AnimationDocument animationDoc = (AnimationDocument) Proxy.newProxyInstance(
                    AnimationDocument.class.getClassLoader(),
                    new Class<?>[] {AnimationDocument.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "scenes" -> List.of(scene);
                        case "currentScene" -> Optional.of(scene);
                        case "name" -> "MainAnim";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "animationDocuments" -> List.of(animationDoc);
                        case "id" -> "model-1";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "active" -> model;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "model" -> modelAccess;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final UiScheduler scheduler = new UiScheduler() {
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
            this.domain = new McpAnimationDomain(cubism, new McpExecutionBridge(scheduler));
            this.catalog = domain.tools();
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String toolName, final Map<String, Object> args) {
            return McpRequestRegistry.inSession("session-1", () -> {
                final var result = catalog.call(toolName, new LinkedHashMap<>(args));
                return (Map<String, Object>) result.get("structuredContent");
            });
        }
    }
}
