package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain.*;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;

import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * Handles physics baking, effects, templates, and parameter bookmarks for {@link McpAnimationDomain}.
 */
final class McpAnimationAuxHandler {

    private final McpAnimationDomain domain;

    McpAnimationAuxHandler(final McpAnimationDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> bakePhysics(final Map<String, Object> args) {
        final String operationId = requireText(args.get("operationId"), "operationId");
        final String requestedAnimName = optionalText(args.get("animationName"));
        final String requestedSceneGuid = optionalText(args.get("sceneGuid"));
        final String requestedTrackGuid = optionalText(args.get("trackGuid"));
        final Optional<Integer> startFrame = args.get("fromFrame") != null
                ? Optional.of(requireInt(args.get("fromFrame"), "fromFrame"))
                : Optional.empty();
        final Optional<Integer> endFrame = args.get("toFrame") != null
                ? Optional.of(requireInt(args.get("toFrame"), "toFrame"))
                : Optional.empty();
        final Set<String> groupIds =
                new LinkedHashSet<>(parseStringList(args.get("physicsGroupIds"), "physicsGroupIds"));
        final Set<ParameterId> outputParamIds = new LinkedHashSet<>();
        for (final String paramId : parseStringList(args.get("outputParameterIds"), "outputParameterIds")) {
            outputParamIds.add(new ParameterId(paramId));
        }
        final Optional<Double> physicsFps = args.get("physicsFps") != null
                ? Optional.of(requireDouble(args.get("physicsFps"), "physicsFps"))
                : Optional.empty();
        final boolean includeBreath = Boolean.FALSE.equals(args.get("excludeBreathParameter"));
        final PhysicsSettings.CurveMode curveMode = args.get("curveMode") != null
                ? parsePhysicsCurveMode(args.get("curveMode"))
                : PhysicsSettings.CurveMode.OPTIMAL_CURVE;
        final boolean duplicateBackup = Boolean.TRUE.equals(args.get("duplicateSceneBackup"));

        final ResolvedPhysicsBakeTarget resolved = domain.execution().ui(() -> {
            final CubismModel activeModel = domain.cubism().model().active();
            if (activeModel == null) {
                throw new NoActiveDocumentException();
            }
            final List<AnimationDocument> documents = activeModel.animationDocuments();
            if (documents.isEmpty()) {
                throw new NoAnimationDocumentException();
            }
            final AnimationDocument document = requestedAnimName == null
                    ? documents.get(0)
                    : documents.stream()
                            .filter(doc -> requestedAnimName.equals(doc.animationName()))
                            .findFirst()
                            .orElseThrow(() ->
                                    new NoSuchElementException("Unknown animation document: " + requestedAnimName));
            final AnimationScene scene = McpAnimationProjection.resolveScene(document, requestedSceneGuid);
            final AnimationTrack track = requestedTrackGuid != null
                    ? McpAnimationProjection.resolveTrack(scene, requestedTrackGuid)
                    : findFirstModelTrack(scene.tracks())
                            .orElseThrow(() -> new NoSuchElementException(
                                    "No LIVE2D_MODEL track found in scene: " + scene.guid()));
            return new ResolvedPhysicsBakeTarget(
                    activeModel, document.animationName(), scene.guid(), scene.name(), track.guid());
        });

        final PhysicsSettings.PhysicsBakeRequest request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget(
                        resolved.animationName(), resolved.sceneGuid(), resolved.trackGuid()),
                startFrame,
                endFrame,
                groupIds,
                outputParamIds,
                physicsFps,
                includeBreath,
                curveMode,
                duplicateBackup);
        final PhysicsSettings.PhysicsBakeResult result =
                domain.execution().stage(() -> resolved.activeModel().bakePhysicsAsync(request));

        final Map<String, Integer> keyframesByParam = new LinkedHashMap<>();
        result.keyframeCountsByParameter().forEach((paramId, count) -> keyframesByParam.put(paramId.value(), count));
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", "bakePhysics");
        out.put("affectedCount", result.totalKeyframesWritten());
        out.put("createdGuid", result.backupSceneGuid().orElse(null));
        out.put("mode", "physics");
        out.put("animationName", result.animationName());
        out.put("sceneGuid", result.sceneGuid());
        out.put("trackGuid", result.trackGuid());
        out.put("startFrame", result.fromFrame());
        out.put("endFrame", result.toFrame());
        out.put("physicsFps", result.framesPerSecond());
        out.put("curveMode", result.curveMode().name());
        out.put("backupSceneGuid", result.backupSceneGuid().orElse(null));
        out.put("backupSceneName", result.backupSceneGuid().isPresent() ? resolved.sceneName() + "_COPY" : null);
        out.put(
                "bakedParameterIds",
                result.keyframeCountsByParameter().keySet().stream()
                        .map(ParameterId::value)
                        .toList());
        out.put("keyframesByParameter", keyframesByParam);
        return McpWriteResults.envelope(out);
    }

    Map<String, Object> bakeEffectToParameters(final Map<String, Object> args, final boolean lipSync) {
        final String operationId = requireText(args.get("operationId"), "operationId");
        final boolean clearSourceEffect = !Boolean.FALSE.equals(args.get("clearSourceEffect"));
        final AnimationDocument document = domain.requireAnimationDocument();
        final AnimationScene scene = McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
        final AnimationTrack track =
                McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
        final AnimationTrack.EffectParameterBakeResult result = lipSync
                ? track.bakeLipSyncToParameters(clearSourceEffect)
                : track.bakeEyeBlinkToParameters(clearSourceEffect);
        final Map<String, Integer> keyframesByParam = new LinkedHashMap<>();
        result.keyframeCountsByParameter().forEach((paramId, count) -> keyframesByParam.put(paramId.value(), count));
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", operationId);
        out.put("action", lipSync ? "bakeLipSync" : "bakeEyeBlink");
        out.put("affectedCount", result.totalKeyframesWritten());
        out.put("createdGuid", null);
        out.put("mode", lipSync ? "lipSync" : "eyeBlink");
        out.put("sceneGuid", scene.guid());
        out.put("trackGuid", track.guid());
        out.put(
                "bakedParameterIds",
                result.bakedParameterIds().stream().map(ParameterId::value).toList());
        out.put("keyframesByParameter", keyframesByParam);
        out.put("clearedSourceEffect", result.clearedSourceEffect());
        return McpWriteResults.envelope(out);
    }

    Map<String, Object> effectsRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track =
                    McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", track.guid());
            out.put(
                    "eyeBlinkEffect",
                    track.eyeBlinkEffect()
                            .map(McpAnimationProjection::projectEyeBlink)
                            .orElse(null));
            out.put(
                    "lipSyncEffect",
                    track.lipSyncEffect()
                            .map(McpAnimationProjection::projectLipSync)
                            .orElse(null));
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    Map<String, Object> effectsWrite(final Map<String, Object> args) {
        return domain.idempotentWrite(EFFECTS_WRITE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final String action = requireText(args.get("action"), "action");
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationTrack track =
                    McpAnimationProjection.resolveTrack(scene, requireText(args.get("trackGuid"), "trackGuid"));
            final boolean active = requireBool(args.get("active"), "active");
            final String name = requireString(args.get("name"), "name");
            final List<ParameterId> targetParameterIds = parseParameterIds(args.get("targetParameterIds"));
            final boolean invert = requireBool(args.get("invert"), "invert");
            final boolean relative = requireBool(args.get("relative"), "relative");
            switch (action) {
                case "setEyeBlink" ->
                    track.setEyeBlinkEffect(
                            new AnimationEyeBlinkEffect(active, name, targetParameterIds, invert, relative));
                case "setLipSync" -> {
                    final String syncGuid = optionalText(args.get("syncTrackGuid"));
                    track.setLipSyncEffect(new AnimationLipSyncEffect(
                            active, name, targetParameterIds, Optional.ofNullable(syncGuid), invert, relative));
                }
                default -> throw new IllegalArgumentException("Unsupported effects action: " + action);
            }
            return writeResult(requireText(args.get("operationId"), "operationId"), action, 1, null);
        });
    }

    Map<String, Object> templateRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final String trackGuid = requireText(args.get("trackGuid"), "trackGuid");
            final int startFrame = requireInt(args.get("startFrame"), "startFrame");
            final int endFrame = requireInt(args.get("endFrame"), "endFrame");
            final AnimationTemplate template = scene.captureTemplate(trackGuid, startFrame, endFrame);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneGuid", scene.guid());
            out.put("trackGuid", trackGuid);
            out.put("startFrame", template.startFrame());
            out.put("endFrame", template.endFrame());
            out.put(
                    "rows",
                    template.rows().stream()
                            .map(McpAnimationProjection::projectTemplateRow)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    Map<String, Object> templateApply(final Map<String, Object> args) {
        return domain.idempotentWrite(TEMPLATE_APPLY, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final String targetTrackGuid = requireText(args.get("targetTrackGuid"), "targetTrackGuid");
            final int targetStartFrame = requireInt(args.get("targetStartFrame"), "targetStartFrame");
            final boolean replaceExisting = Boolean.TRUE.equals(args.get("replaceExisting"));
            final AnimationTemplate template = McpAnimationProjection.parseTemplate(args.get("template"));
            final AnimationTemplateApplyResult result =
                    scene.applyTemplate(template, targetTrackGuid, targetStartFrame, replaceExisting);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operationId", requireText(args.get("operationId"), "operationId"));
            out.put("action", "applyTemplate");
            out.put("affectedCount", result.writtenKeyframes());
            out.put("createdGuid", null);
            out.put("matchedAttributes", result.matchedAttributes());
            out.put("writtenKeyframes", result.writtenKeyframes());
            out.put("unmatchedAttributeIds", result.unmatchedAttributeIds());
            return McpWriteResults.envelope(out);
        });
    }

    Map<String, Object> bookmarkRead(final Map<String, Object> args) {
        try {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot snapshot =
                    domain.cubism().animationParameterBookmarks().scene(scene.name());
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sceneName", scene.name());
            out.put("sceneGuid", scene.guid());
            out.put("carrierTrackGuids", snapshot.carrierTrackGuids());
            out.put(
                    "tracks",
                    snapshot.tracks().stream()
                            .map(McpAnimationProjection::projectBookmarkTrack)
                            .toList());
            return McpWriteResults.envelope(out);
        } catch (RuntimeException failure) {
            return error(errorCode(failure));
        }
    }

    Map<String, Object> bookmarkWrite(final Map<String, Object> args) {
        return domain.idempotentWrite(BOOKMARK_WRITE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final String action = requireText(args.get("action"), "action");
            final String operationId = requireText(args.get("operationId"), "operationId");
            final AnimationParameterBookmarkService bookmarks = domain.cubism().animationParameterBookmarks();
            final String sceneName = scene.name();
            switch (action) {
                case "createLabel" ->
                    bookmarks.createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireString(args.get("title"), "title"),
                            parseParameterIds(args.get("paramIds")),
                            McpAnimationProjection.parseBookmarkPosition(args)));
                case "renameLabel" ->
                    bookmarks.renameLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            requireString(args.get("title"), "title"));
                case "updateParameters" ->
                    bookmarks.updateLabelParameters(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            parseParameterIds(args.get("paramIds")));
                case "updatePosition" ->
                    bookmarks.updateLabelPosition(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            McpAnimationProjection.parseBookmarkPosition(args));
                case "deleteLabel" ->
                    bookmarks.deleteLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"));
                case "moveLabel" ->
                    bookmarks.moveLabel(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("labelIndex"), "labelIndex"),
                            requireInt(args.get("toIndex"), "toIndex"));
                case "moveCarrierTrack" ->
                    bookmarks.moveCarrierTrack(
                            sceneName,
                            requireText(args.get("trackGuid"), "trackGuid"),
                            requireInt(args.get("toIndex"), "toIndex"));
                case "copyLabels" -> {
                    final AnimationParameterBookmarkService.ParameterBookmarkCopyResult copied =
                            bookmarks.copyLabels(new AnimationParameterBookmarkService.ParameterBookmarkCopyRequest(
                                    sceneName,
                                    requireText(args.get("sourceTrackGuid"), "sourceTrackGuid"),
                                    McpAnimationProjection.requireTextList(
                                            args.get("targetTrackGuids"), "targetTrackGuids"),
                                    McpAnimationProjection.parseIntegerList(args.get("labelIndices")),
                                    McpAnimationProjection.parseConflictPolicy(args.get("conflictPolicy"))));
                    final Map<String, Object> copyOut = new LinkedHashMap<>();
                    copyOut.put("ok", true);
                    copyOut.put("operationId", operationId);
                    copyOut.put("action", action);
                    copyOut.put("affectedCount", copied.copiedCount());
                    copyOut.put("skippedCount", copied.skippedCount());
                    copyOut.put(
                            "targets",
                            copied.targets().stream()
                                    .map(McpAnimationProjection::projectBookmarkCopyTarget)
                                    .toList());
                    return McpWriteResults.envelope(copyOut);
                }
                default -> throw new IllegalArgumentException("Unsupported bookmark action: " + action);
            }
            return writeResult(operationId, action, 1, null);
        });
    }
}
