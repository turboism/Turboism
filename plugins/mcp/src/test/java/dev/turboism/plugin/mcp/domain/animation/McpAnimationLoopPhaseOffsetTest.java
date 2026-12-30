package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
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
 * Verifies {@link McpAnimationDomain#LOOP_PHASE_OFFSET} dry-run preview, atomic commit with
 * idempotency replay and conflict detection, cascade offsets, seam continuity payloads,
 * {@code PREFLIGHT_FAILED} diagnostics, and reviewed Cubism version support.
 */
class McpAnimationLoopPhaseOffsetTest {

    @Test
    @SuppressWarnings("unchecked")
    void loopPhaseOffsetSupportsDryRunCommitIdempotentReplayConflictAndPreflightFailure() {
        final Fixture fixture = new Fixture();

        // 1. Dry-run preview (zero mutation, no operationId required)
        final Map<String, Object> dryRun = fixture.call(
                McpAnimationDomain.LOOP_PHASE_OFFSET,
                Map.of(
                        "sceneGuid",
                        "scene-1",
                        "loopStartFrame",
                        0,
                        "loopEndFrame",
                        60,
                        "attributeGuids",
                        List.of("attr-hair-front", "attr-hair-side"),
                        "basePhaseOffsetFrames",
                        10,
                        "cascadeStepFrames",
                        5,
                        "dryRun",
                        true));
        assertEquals(true, dryRun.get("ok"), "phaseOffset dryRun=" + dryRun);
        assertEquals(true, dryRun.get("dryRun"));
        assertEquals(true, dryRun.get("valid"));
        assertEquals(0, dryRun.get("loopStartFrame"));
        assertEquals(60, dryRun.get("loopEndFrame"));
        assertEquals(10, dryRun.get("basePhaseOffsetFrames"));
        assertEquals(5, dryRun.get("cascadeStepFrames"));
        assertEquals(2, dryRun.get("affectedAttributes"));
        assertEquals(4, dryRun.get("movedKeyframes"));
        assertEquals(2, dryRun.get("boundaryKeyframesInserted"));
        assertEquals(0, fixture.applyCalls);
        assertEquals(1, fixture.planCalls);

        final List<Map<String, Object>> planSummaries = (List<Map<String, Object>>) dryRun.get("attributeSummaries");
        assertEquals(2, planSummaries.size());
        assertEquals(10, planSummaries.get(0).get("appliedOffsetFrames"));
        assertEquals(15, planSummaries.get(1).get("appliedOffsetFrames"));
        final Map<String, Object> afterCont =
                (Map<String, Object>) planSummaries.get(0).get("afterContinuity");
        assertNotNull(afterCont);
        assertEquals(true, afterCont.get("valueContinuous"));
        assertEquals(true, afterCont.get("tangentContinuous"));

        // 2. Commit with dryRun=false
        final Map<String, Object> commitArgs = Map.of(
                "operationId",
                "op-phase-1",
                "sceneGuid",
                "scene-1",
                "loopStartFrame",
                0,
                "loopEndFrame",
                60,
                "attributeGuids",
                List.of("attr-hair-front", "attr-hair-side"),
                "basePhaseOffsetFrames",
                10,
                "cascadeStepFrames",
                5,
                "dryRun",
                false);
        final Map<String, Object> commit = fixture.call(McpAnimationDomain.LOOP_PHASE_OFFSET, commitArgs);
        assertEquals(true, commit.get("ok"));
        assertEquals(false, commit.get("dryRun"));
        assertEquals("cyclicPhaseOffset", commit.get("action"));
        assertEquals(2, commit.get("affectedAttributes"));
        assertEquals(4, commit.get("movedKeyframes"));
        assertEquals(2, commit.get("boundaryKeyframesInserted"));
        assertEquals(1, fixture.applyCalls);

        // 3. Idempotent replay returns cached envelope without re-invoking host
        final Map<String, Object> replay = fixture.call(McpAnimationDomain.LOOP_PHASE_OFFSET, commitArgs);
        assertEquals(commit, replay);
        assertEquals(1, fixture.applyCalls);

        // 4. Operation ID conflict on mutated arguments
        final Map<String, Object> conflict = fixture.call(
                McpAnimationDomain.LOOP_PHASE_OFFSET,
                Map.of(
                        "operationId",
                        "op-phase-1",
                        "sceneGuid",
                        "scene-1",
                        "loopStartFrame",
                        0,
                        "loopEndFrame",
                        60,
                        "attributeGuids",
                        List.of("attr-hair-front"),
                        "basePhaseOffsetFrames",
                        12,
                        "dryRun",
                        false));
        assertEquals("OPERATION_ID_CONFLICT", conflict.get("error"));

        // 5. Preflight failure surfaces structured issues
        fixture.failNextPreflight = true;
        final Map<String, Object> failed = fixture.call(
                McpAnimationDomain.LOOP_PHASE_OFFSET,
                Map.of(
                        "operationId",
                        "op-phase-fail",
                        "sceneGuid",
                        "scene-1",
                        "loopStartFrame",
                        0,
                        "loopEndFrame",
                        60,
                        "attributeGuids",
                        List.of("attr-unclosed"),
                        "basePhaseOffsetFrames",
                        10,
                        "dryRun",
                        false));
        assertEquals(false, failed.get("ok"));
        assertEquals("PREFLIGHT_FAILED", failed.get("error"));
        final List<Map<String, Object>> issues = (List<Map<String, Object>>) failed.get("issues");
        assertNotNull(issues);
        assertFalse(issues.isEmpty());
        assertEquals("LOOP_NOT_CLOSED", issues.get(0).get("code"));
    }

    @Test
    void loopPhaseOffsetSupportsAllReviewedCubismVersions() {
        final Fixture fixture = new Fixture();
        final var tool = fixture.catalog.registration(McpAnimationDomain.LOOP_PHASE_OFFSET);
        final var support = tool.versionSupport();
        assertTrue(support.supportedVersions().contains("5.0.00"), "must admit 5.0.00");
        assertTrue(support.supportedVersions().contains("5.3.05"), "must admit 5.3.05");
    }

    @Test
    void sharedCodecValidatesEnumsAndOptionalBooleanConsistently() {
        assertEquals(
                AnimationLoopUnclosedPolicy.AUTO_CLOSE,
                McpAnimationValueCodec.parseEnum(
                        "auto_close", AnimationLoopUnclosedPolicy.class, "unclosedLoopPolicy"));
        final IllegalArgumentException badEnum = assertThrows(
                IllegalArgumentException.class,
                () -> McpAnimationValueCodec.parseEnum(
                        "BOGUS", AnimationLoopUnclosedPolicy.class, "unclosedLoopPolicy"));
        assertEquals("Unsupported unclosedLoopPolicy: BOGUS", badEnum.getMessage());
        assertThrows(
                IllegalArgumentException.class,
                () -> McpAnimationValueCodec.parseEnum(null, AnimationLoopUnclosedPolicy.class, "unclosedLoopPolicy"));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpAnimationValueCodec.parseEnum(123, AnimationLoopUnclosedPolicy.class, "unclosedLoopPolicy"));

        assertFalse(McpAnimationValueCodec.optionalBoolean(null, false));
        assertTrue(McpAnimationValueCodec.optionalBoolean(null, true));
        assertTrue(McpAnimationValueCodec.optionalBoolean(Boolean.TRUE, false));
        final IllegalArgumentException badBool = assertThrows(
                IllegalArgumentException.class, () -> McpAnimationValueCodec.optionalBoolean("true", false));
        assertEquals("Expected boolean value", badBool.getMessage());
    }

    private static final class Fixture {
        int planCalls;
        int applyCalls;
        boolean failNextPreflight;
        final McpAnimationDomain domain;
        final McpToolCatalog catalog;

        Fixture() {
            final AnimationCurveTools.LoopSeamContinuity c1 = new AnimationCurveTools.LoopSeamContinuity(
                    0.0,
                    0.0,
                    0.0,
                    java.util.OptionalDouble.of(0.5),
                    java.util.OptionalDouble.of(0.5),
                    java.util.OptionalDouble.of(0.0),
                    true,
                    true);
            final AnimationScene scene = (AnimationScene) Proxy.newProxyInstance(
                    AnimationScene.class.getClassLoader(),
                    new Class<?>[] {AnimationScene.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> "scene-1";
                        case "name" -> "Scene1";
                        case "planCyclicPhaseOffset" -> {
                            planCalls++;
                            final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                            final var plans =
                                    new java.util.ArrayList<AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan>();
                            for (int i = 0; i < req.attributeGuids().size(); i++) {
                                final int offset = req.basePhaseOffsetFrames() + i * req.cascadeStepFrames();
                                plans.add(new AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan(
                                        "track-1",
                                        req.attributeGuids().get(i),
                                        AnimationAttributeKind.FLOAT,
                                        offset,
                                        2,
                                        1,
                                        List.of(),
                                        List.of(),
                                        Optional.of(c1),
                                        Optional.of(c1)));
                            }
                            yield new AnimationCyclicPhaseOffsetPlan(
                                    req.loopStartFrame(),
                                    req.loopEndFrame(),
                                    req.basePhaseOffsetFrames(),
                                    req.cascadeStepFrames(),
                                    plans,
                                    List.of());
                        }
                        case "applyCyclicPhaseOffset" -> {
                            applyCalls++;
                            if (failNextPreflight) {
                                failNextPreflight = false;
                                throw new AnimationTimelineEditException(List.of(new AnimationTimelineEditIssue(
                                        AnimationTimelineEditIssue.EditIssueCode.LOOP_NOT_CLOSED,
                                        Optional.of("track-1"),
                                        Optional.of("attr-unclosed"),
                                        OptionalInt.of(0),
                                        OptionalInt.of(60),
                                        "Loop seam is not closed")));
                            }
                            final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                            final var summaries =
                                    new java.util.ArrayList<AnimationCyclicPhaseOffsetResult.AttributeSummary>();
                            for (int i = 0; i < req.attributeGuids().size(); i++) {
                                final int offset = req.basePhaseOffsetFrames() + i * req.cascadeStepFrames();
                                summaries.add(new AnimationCyclicPhaseOffsetResult.AttributeSummary(
                                        "track-1",
                                        req.attributeGuids().get(i),
                                        offset,
                                        2,
                                        1,
                                        Optional.of(c1),
                                        Optional.of(c1)));
                            }
                            yield new AnimationCyclicPhaseOffsetResult(
                                    req.loopStartFrame(),
                                    req.loopEndFrame(),
                                    req.basePhaseOffsetFrames(),
                                    req.cascadeStepFrames(),
                                    summaries.size(),
                                    summaries.size() * 2,
                                    summaries.size(),
                                    summaries);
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
