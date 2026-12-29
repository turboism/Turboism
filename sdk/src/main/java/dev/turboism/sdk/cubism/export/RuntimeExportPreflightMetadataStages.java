package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Package-private collaborator executing EXP3, POSE3, USERDATA3, FADE, CDI3, MODEL3, and PHYSICS3
 * preflight stages for {@link RuntimeExportPreflightEngine}.
 */
final class RuntimeExportPreflightMetadataStages {

    private static final Set<String> VALID_EXP3_BLENDS = Set.of("Add", "Multiply", "Overwrite");
    private static final int MIN_V5_3_MAJOR = 5;
    private static final int MIN_V5_3_MINOR = 3;
    private static final int MIN_CDI_ARTMESH_PATCH = 5;

    private RuntimeExportPreflightMetadataStages() {}

    static PreflightIssueCollector.StageOutcome runExp3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final List<AnimationScene> scenes,
            final List<PreflightSceneIndex> sceneIndices,
            final NativeExpressionPoseService expressionPose,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeExpressions()) {
            return PreflightIssueCollector.StageOutcome.skipped("Expression checks disabled by options.");
        }
        int checkedCount = 0;

        for (final RuntimeAnimationExportSettings.ExpressionParameter ep : animSettings.expressionParameters()) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            checkedCount++;
            validateExpressionParam("expression", ep.id(), ep.value(), ep.blend(), index, collector);
        }

        if (expressionPose != null) {
            try {
                final NativeExpressionPoseService.ViewerWindowState ws = expressionPose.windowState();
                if (ws != null && ws.projectLoaded()) {
                    for (final NativeExpressionPoseService.ExpressionSnapshot expr : expressionPose.listExpressions()) {
                        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                        checkedCount++;
                        for (final NativeExpressionPoseService.ExpressionParameterSnapshot p : expr.parameters()) {
                            if (!p.enabled()) {
                                continue;
                            }
                            validateExpressionParam(
                                    expr.name(),
                                    p.parameterId(),
                                    p.value(),
                                    p.blendMode().exp3Name(),
                                    index,
                                    collector);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable; do not fabricate errors.
            }
        }

        if (!animSettings.expressionParameters().isEmpty() || !scenes.isEmpty()) {
            try {
                if (!animSettings.expressionParameters().isEmpty()) {
                    RuntimeAnimationExporter.validateExp3Preflight(index.parameters, animSettings);
                } else {
                    final PreflightSceneIndex firstScene = sceneIndices.get(0);
                    RuntimeAnimationExporter.validateExp3Preflight(
                            firstScene.scene, firstScene.exportableAttributes, animSettings);
                }
            } catch (RuntimeException failure) {
                collector.add(
                        RuntimeExportPreflightStage.EXP3,
                        model.id().value(),
                        "expression",
                        animSettings.baseName(),
                        "EXP3_SCHEMA_VALIDATION_FAILED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Expression3 serialization/schema check failed: "
                                + RuntimeExportPreflightEngine.safeMessage(failure),
                        "Verify expression parameter IDs, finite values, blend modes, and fade timings.",
                        List.of(model.id().value()));
            }
        }

        if (checkedCount == 0 && scenes.isEmpty()) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "No explicit or Original Workflow expressions configured.");
        }
        return PreflightIssueCollector.StageOutcome.ran("Checked " + checkedCount + " expression entry/entries.");
    }

    private static void validateExpressionParam(
            final String exprName,
            final String paramId,
            final double value,
            final String blend,
            final PreflightModelIndex index,
            final PreflightIssueCollector collector) {
        if (paramId == null || paramId.isBlank() || !index.parameterIds.contains(paramId)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_UNRESOLVED_PARAMETER_REF",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' references unknown parameter '" + paramId + "'.",
                    "Bind expression '" + exprName + "' to an existing model parameter or remove '" + paramId + "'.",
                    paramId == null || paramId.isBlank() ? List.of() : List.of(paramId));
        }
        if (!Double.isFinite(value)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_VALUE",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' has non-finite value for parameter '" + paramId + "'.",
                    "Set a finite numeric value on parameter '" + paramId + "' in expression '" + exprName + "'.",
                    paramId == null ? List.of() : List.of(paramId));
        }
        if (blend == null || !VALID_EXP3_BLENDS.contains(blend)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_BLEND_MODE",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' uses unsupported blend mode '" + blend + "' for parameter '"
                            + paramId + "'.",
                    "Use one of Add, Multiply, or Overwrite.",
                    paramId == null ? List.of() : List.of(paramId));
        }
    }

    static PreflightIssueCollector.StageOutcome runPose3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final NativeExpressionPoseService expressionPose,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePose()) {
            return PreflightIssueCollector.StageOutcome.skipped("Pose checks disabled by options.");
        }
        final List<List<RuntimeAnimationExportSettings.PosePart>> groupsToCheck = new ArrayList<>();
        groupsToCheck.addAll(animSettings.poseGroups());

        if (groupsToCheck.isEmpty() && expressionPose != null) {
            try {
                final NativeExpressionPoseService.ViewerWindowState ws = expressionPose.windowState();
                if (ws != null && ws.projectLoaded()) {
                    final NativeExpressionPoseService.PoseSnapshot pose = expressionPose.pose();
                    if (pose != null && pose.groups() != null) {
                        for (final NativeExpressionPoseService.PoseGroupSnapshot group : pose.groups()) {
                            final List<RuntimeAnimationExportSettings.PosePart> converted = new ArrayList<>();
                            for (final NativeExpressionPoseService.PosePartRowSnapshot row : group.parts()) {
                                final List<String> links = (row.linkPartId() == null
                                                || row.linkPartId().isBlank())
                                        ? List.of()
                                        : List.of(row.linkPartId());
                                converted.add(new RuntimeAnimationExportSettings.PosePart(row.partId(), links));
                            }
                            if (!converted.isEmpty()) {
                                groupsToCheck.add(converted);
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable.
            }
        }

        if (groupsToCheck.isEmpty()) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "No explicit or Original Workflow pose groups configured.");
        }

        final Set<String> seenAcrossGroups = new HashSet<>();
        for (int g = 0; g < groupsToCheck.size(); g++) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            final String groupLabel = "PoseGroup[" + g + "]";
            for (final RuntimeAnimationExportSettings.PosePart part : groupsToCheck.get(g)) {
                RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                final String partId = part.id();
                if (!index.partIds.contains(partId)) {
                    collector.add(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_UNRESOLVED_PART_REF",
                            RuntimeExportPreflightSeverity.ERROR,
                            groupLabel + " references unknown part '" + partId + "'.",
                            "Replace or remove missing part '" + partId + "' in " + groupLabel + ".",
                            List.of(partId));
                }
                if (!seenAcrossGroups.add(partId)) {
                    collector.add(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_DUPLICATE_PART_IN_GROUPS",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Part '" + partId + "' appears in multiple pose groups.",
                            "Keep each mutually exclusive part in at most one pose group.",
                            List.of(partId));
                }
                for (final String linkId : part.link()) {
                    if (!index.partIds.contains(linkId)) {
                        collector.add(
                                RuntimeExportPreflightStage.POSE3,
                                linkId,
                                "part",
                                groupLabel,
                                "POSE3_UNRESOLVED_LINK_PART_REF",
                                RuntimeExportPreflightSeverity.ERROR,
                                "Pose part '" + partId + "' links unknown part '" + linkId + "'.",
                                "Update or remove missing linked part '" + linkId + "' on '" + partId + "'.",
                                List.of(partId, linkId));
                    }
                }
            }
        }

        try {
            final RuntimeAnimationExportSettings poseSettings = new RuntimeAnimationExportSettings(
                    animSettings.baseName(),
                    Set.of(RuntimeAnimationAssetKind.POSE3),
                    animSettings.fadeInTime(),
                    animSettings.fadeOutTime(),
                    List.of(),
                    groupsToCheck,
                    List.of());
            RuntimeAnimationExporter.validatePose3Preflight(index.parts, poseSettings);
        } catch (RuntimeException failure) {
            collector.add(
                    RuntimeExportPreflightStage.POSE3,
                    model.id().value(),
                    "pose_group",
                    animSettings.baseName(),
                    "POSE3_SCHEMA_VALIDATION_FAILED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Pose3 serialization/schema check failed: " + RuntimeExportPreflightEngine.safeMessage(failure),
                    "Verify pose group part IDs and fade timings.",
                    List.of(model.id().value()));
        }

        return PreflightIssueCollector.StageOutcome.ran("Checked " + groupsToCheck.size() + " pose group(s).");
    }

    static PreflightIssueCollector.StageOutcome runUserData3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final List<AnimationScene> scenes,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeUserData()) {
            return PreflightIssueCollector.StageOutcome.skipped("UserData checks disabled by options.");
        }
        int checked = 0;

        for (final RuntimeAnimationExportSettings.UserDataEntry entry : animSettings.userData()) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            checked++;
            if ("ArtMesh".equals(entry.target()) && !index.drawableIds.contains(entry.id())) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        entry.id(),
                        "art_mesh",
                        entry.id(),
                        "USERDATA3_UNRESOLVED_TARGET_REF",
                        RuntimeExportPreflightSeverity.ERROR,
                        "UserData3 entry targets unknown ArtMesh '" + entry.id() + "'.",
                        "Remove the stale UserData3 entry or target an existing ArtMesh ID.",
                        List.of(entry.id()));
            }
        }

        for (final RuntimeAnimationExportSettings.MotionUserDataEvent event : animSettings.motionUserData()) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            checked++;
            if (!Double.isFinite(event.time()) || event.time() < 0.0) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_INVALID_MOTION_EVENT",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Motion user-data event has invalid time (" + event.time() + ").",
                        "Use finite non-negative event timestamps.",
                        List.of(model.id().value()));
            }
        }

        final AnimationScene firstScene = scenes.isEmpty() ? null : scenes.get(0);
        if (checked > 0 || firstScene != null) {
            try {
                RuntimeAnimationExporter.validateUserData3Preflight(firstScene, index.drawables, animSettings);
            } catch (RuntimeException failure) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_SCHEMA_VALIDATION_FAILED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "UserData3 serialization/schema check failed: "
                                + RuntimeExportPreflightEngine.safeMessage(failure),
                        "Verify ArtMesh user data entries and scene markers.",
                        List.of(model.id().value()));
            }
            return PreflightIssueCollector.StageOutcome.ran(
                    "Checked " + checked + " explicit user-data entry/entries.");
        }
        return PreflightIssueCollector.StageOutcome.skipped("No user-data entries or animation scenes configured.");
    }

    static PreflightIssueCollector.StageOutcome runFadeStage(
            final PreflightModelIndex index,
            final List<PreflightSceneIndex> sceneIndices,
            final RuntimeAnimationExportSettings animSettings,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        int checked = 0;

        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeInTimes().entrySet()) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeInTime", index, collector);
        }
        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeOutTimes().entrySet()) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeOutTime", index, collector);
        }

        if (!sceneIndices.isEmpty()) {
            for (final PreflightSceneIndex sceneIndex : sceneIndices) {
                RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                final AnimationScene scene = sceneIndex.scene;
                if (!Double.isFinite(scene.framesPerSecond()) || scene.framesPerSecond() <= 0.0) {
                    continue;
                }
                try {
                    RuntimeAnimationExporter.validateFadePreflight(sceneIndex.exportableAttributes, animSettings);
                } catch (RuntimeException failure) {
                    collector.add(
                            RuntimeExportPreflightStage.FADE,
                            scene.guid() == null ? "" : scene.guid(),
                            "animation_scene",
                            scene.name(),
                            "FADE_SCHEMA_VALIDATION_FAILED",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Fade serialization/schema check failed for scene '" + scene.name() + "': "
                                    + RuntimeExportPreflightEngine.safeMessage(failure),
                            "Verify parameter fade times are finite and non-negative.",
                            List.of(scene.guid() == null ? "" : scene.guid()));
                }
            }
            return PreflightIssueCollector.StageOutcome.ran(
                    "Checked fade settings across " + sceneIndices.size() + " scene(s).");
        }
        if (checked == 0) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "No animation scenes or parameter fade overrides configured.");
        }
        return PreflightIssueCollector.StageOutcome.ran("Checked " + checked + " parameter fade override(s).");
    }

    private static void validateFadeParam(
            final String paramId,
            final Double time,
            final String field,
            final PreflightModelIndex index,
            final PreflightIssueCollector collector) {
        if (paramId == null || !index.parameterIds.contains(paramId)) {
            collector.add(
                    RuntimeExportPreflightStage.FADE,
                    paramId == null ? "" : paramId,
                    "parameter",
                    paramId == null ? "" : paramId,
                    "FADE_UNRESOLVED_PARAMETER_REF",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Fade override '" + field + "' references unknown parameter '" + paramId + "'.",
                    "Remove or update the fade override for missing parameter '" + paramId + "'.",
                    paramId == null ? List.of() : List.of(paramId));
        }
        if (time == null || !Double.isFinite(time) || time < 0.0) {
            collector.add(
                    RuntimeExportPreflightStage.FADE,
                    paramId == null ? "" : paramId,
                    "parameter",
                    paramId == null ? "" : paramId,
                    "FADE_INVALID_TIME",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Parameter '" + paramId + "' has invalid " + field + " (" + time + ").",
                    "Set a finite non-negative duration in seconds.",
                    paramId == null ? List.of() : List.of(paramId));
        }
    }

    static PreflightIssueCollector.StageOutcome runCdi3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final String hostVersion,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeDisplayInfo()) {
            return PreflightIssueCollector.StageOutcome.skipped("Display info (cdi3) checks disabled by options.");
        }
        final List<ParameterGroup> groups = RuntimeExportPreflightEngine.safeList(
                () -> model.parameterGroups().all());
        for (final ParameterGroup group : groups) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            final String groupId = group.id().value();
            final String groupName = group.name().orElse(groupId);
            for (final ParameterId paramId : RuntimeExportPreflightEngine.safeList(group::parameterIds)) {
                if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.add(
                            RuntimeExportPreflightStage.CDI3,
                            groupId,
                            "parameter_group",
                            groupName,
                            "CDI3_UNRESOLVED_GROUP_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Parameter group '" + groupName + "' references unknown parameter '" + missing + "'.",
                            "Remove stale parameter '" + missing + "' from parameter group '" + groupName + "'.",
                            missing.isEmpty() ? List.of(groupId) : List.of(groupId, missing));
                }
            }
        }

        final boolean requestsArtMeshDisplayInfo = opts.mocExportSettings()
                .map(CubismMocExportSettings::includeArtMeshDisplayInfo)
                .orElse(false);
        if (requestsArtMeshDisplayInfo
                && hostVersion != null
                && !hostVersion.isBlank()
                && !RuntimeExportPreflightEngine.isVersionAtLeast(
                        hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, MIN_CDI_ARTMESH_PATCH)) {
            collector.add(
                    RuntimeExportPreflightStage.CDI3,
                    model.id().value(),
                    "model",
                    RuntimeExportPreflightEngine.safeModelName(model),
                    "CDI3_ARTMESH_DISPLAY_INFO_UNSUPPORTED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "ArtMesh display info in .cdi3.json requires Cubism Editor 5.3.05+ (host is " + hostVersion + ").",
                    "Disable includeArtMeshDisplayInfo or upgrade Cubism Editor to 5.3.05+.",
                    List.of(model.id().value()));
        }

        return PreflightIssueCollector.StageOutcome.ran(
                "Checked " + groups.size() + " parameter group(s) and display info settings.");
    }

    static PreflightIssueCollector.StageOutcome runModel3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final OwHitAreaService owHitAreas,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        int hitAreaCount = 0;
        if (opts.includeHitAreas() && owHitAreas != null) {
            try {
                final List<OwHitAreaService.HitAreaSnapshot> hitAreas = owHitAreas.listHitAreas();
                hitAreaCount = hitAreas.size();
                for (final OwHitAreaService.HitAreaSnapshot hitArea : hitAreas) {
                    RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                    if (hitArea.name().isBlank()) {
                        collector.add(
                                RuntimeExportPreflightStage.MODEL3,
                                hitArea.id(),
                                "hit_area",
                                hitArea.id(),
                                "MODEL3_INVALID_HIT_AREA_NAME",
                                RuntimeExportPreflightSeverity.ERROR,
                                "HitArea '" + hitArea.id() + "' has a blank display name.",
                                "Assign a non-blank name (e.g. 'Head' or 'Body') to the HitArea.",
                                List.of(hitArea.id()));
                    }
                    if (!index.drawableIds.contains(hitArea.drawableId())) {
                        collector.add(
                                RuntimeExportPreflightStage.MODEL3,
                                hitArea.drawableId(),
                                "hit_area",
                                hitArea.name(),
                                "MODEL3_UNRESOLVED_HIT_AREA_DRAWABLE",
                                RuntimeExportPreflightSeverity.ERROR,
                                "HitArea '" + hitArea.name() + "' references unknown ArtMesh '" + hitArea.drawableId()
                                        + "'.",
                                "Rebind HitArea '" + hitArea.name() + "' to an existing ArtMesh or delete it.",
                                List.of(hitArea.id(), hitArea.drawableId()));
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable.
            }
        }

        try {
            final EffectParameterGroups effectGroups = model.effectParameterGroups();
            if (effectGroups != null) {
                checkEffectGroup(effectGroups.eyeBlinkParameterIds(), "EyeBlink", index, collector, cancelled);
                checkEffectGroup(effectGroups.lipSyncParameterIds(), "LipSync", index, collector, cancelled);
            }
        } catch (UnsupportedOperationException ignored) {
            // Backend does not expose effect parameter groups.
        }

        for (final Drawable drawable : index.drawables) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            final String drawableId = drawable.id().value();
            final String drawableName = RuntimeExportPreflightEngine.safeName(drawable);
            for (final ArtMeshId maskId : RuntimeExportPreflightEngine.safeList(drawable::maskIds)) {
                if (maskId == null || !index.drawableIds.contains(maskId.value())) {
                    final String missing = maskId == null ? "" : maskId.value();
                    collector.add(
                            RuntimeExportPreflightStage.MODEL3,
                            drawableId,
                            "art_mesh",
                            drawableName,
                            "MODEL3_UNRESOLVED_CLIP_MASK_REF",
                            RuntimeExportPreflightSeverity.ERROR,
                            "ArtMesh '" + drawableId + "' references unknown clipping mask ArtMesh '" + missing + "'.",
                            "Remove missing clipping mask '" + missing + "' from ArtMesh '" + drawableId + "'.",
                            missing.isEmpty() ? List.of(drawableId) : List.of(drawableId, missing));
                }
            }
        }

        return PreflightIssueCollector.StageOutcome.ran("Checked " + hitAreaCount + " HitArea(s), effect groups, and "
                + index.drawables.size() + " drawable attachment(s).");
    }

    private static void checkEffectGroup(
            final List<ParameterId> ids,
            final String groupName,
            final PreflightModelIndex index,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (ids == null) {
            return;
        }
        for (final ParameterId paramId : ids) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                final String missing = paramId == null ? "" : paramId.value();
                collector.add(
                        RuntimeExportPreflightStage.MODEL3,
                        missing,
                        "parameter",
                        groupName,
                        "MODEL3_UNRESOLVED_EFFECT_GROUP_PARAMETER",
                        RuntimeExportPreflightSeverity.ERROR,
                        groupName + " group references unknown parameter '" + missing + "'.",
                        "Remove missing parameter '" + missing + "' from the " + groupName + " group.",
                        missing.isEmpty() ? List.of(groupName) : List.of(groupName, missing));
            }
        }
    }

    static PreflightIssueCollector.StageOutcome runPhysics3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final PhysicsSimulatorService physicsSimulator,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePhysics()) {
            return PreflightIssueCollector.StageOutcome.skipped("Physics checks disabled by options.");
        }
        final PhysicsSettings physics;
        try {
            physics = model.physicsSettings();
        } catch (UnsupportedOperationException unavailable) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "Physics settings access is unavailable on this backend.");
        }
        if (physics == null) {
            return PreflightIssueCollector.StageOutcome.skipped("No physics settings configured.");
        }

        final Integer fps = physics.settingFps();
        if (fps != null && fps <= 0) {
            collector.add(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    RuntimeExportPreflightEngine.safeModelName(model),
                    "PHYSICS3_INVALID_FPS",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Physics settings FPS (" + fps + ") must be positive.",
                    "Set a positive physics FPS (e.g. 30 or 60) in Physics Settings.",
                    List.of(model.id().value()));
        }

        final List<PhysicsSettingsSource> sources = RuntimeExportPreflightEngine.safeList(physics::sources);
        for (final PhysicsSettingsSource source : sources) {
            RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
            final String groupId = source.id() == null ? "" : source.id();
            final String groupName = source.name() == null ? groupId : source.name();
            for (final PhysicsSettings.InputBinding input : RuntimeExportPreflightEngine.safeList(source::inputs)) {
                RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                final String paramId = input.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_INPUT_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' reads unknown input parameter '" + paramId + "'.",
                            "Rebind or remove input parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
            }
            final int vertexCount = source.vertexCount();
            final List<PhysicsSettings.OutputBinding> outputs = RuntimeExportPreflightEngine.safeList(source::outputs);
            for (final PhysicsSettings.OutputBinding output : outputs) {
                RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
                final String paramId = output.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_OUTPUT_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' drives unknown output parameter '" + paramId + "'.",
                            "Rebind or remove output parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
                if (vertexCount > 0 && output.vertexIndex() >= vertexCount) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_OUTPUT_VERTEX_OUT_OF_RANGE",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' output '" + paramId + "' references vertex index "
                                    + output.vertexIndex() + " (vertex count is " + vertexCount + ").",
                            "Set output vertex index within [0, " + (vertexCount - 1) + "] or add pendulum vertices.",
                            List.of(groupId, paramId));
                }
            }
            if (source.enabled() && !outputs.isEmpty() && vertexCount < 2) {
                collector.add(
                        RuntimeExportPreflightStage.PHYSICS3,
                        groupId,
                        "physics_group",
                        groupName,
                        "PHYSICS3_INSUFFICIENT_VERTICES",
                        RuntimeExportPreflightSeverity.WARNING,
                        "Enabled physics group '" + groupName + "' has outputs but fewer than 2 pendulum vertices.",
                        "Add at least 2 pendulum vertices to physics group '" + groupName + "'.",
                        List.of(groupId));
            }
        }

        if (!sources.isEmpty()
                && (physicsSimulator == null || physicsSimulator == PhysicsSimulatorService.unavailable())) {
            collector.add(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    RuntimeExportPreflightEngine.safeModelName(model),
                    "PHYSICS3_SIMULATOR_UNAVAILABLE",
                    RuntimeExportPreflightSeverity.WARNING,
                    "Native physics simulator service is unavailable; runtime physics3 export will rely on static settings.",
                    "Open Physics Settings in Cubism Editor if FPS-baked physics export is required.",
                    List.of(model.id().value()));
        }

        return PreflightIssueCollector.StageOutcome.ran("Checked " + sources.size() + " physics group(s).");
    }
}
