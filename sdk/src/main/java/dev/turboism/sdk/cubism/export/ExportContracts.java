package dev.turboism.sdk.cubism.export;

import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.isVersionAtLeast;
import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.runSchemaCheck;
import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.safeList;
import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.safeModelName;
import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.safeName;
import static dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.throwIfCancelled;

import dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.IssueCollector;
import dev.turboism.sdk.cubism.export.MocTargetCapabilityMatrix.StageOutcome;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.ModelIndex;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.SceneIndex;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

final class ExportContracts {

    static final int MAX_KEY_LENGTH = 128;
    static final Pattern KEY_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,127}");
    private static final Set<String> EXP3_BLENDS = Set.of("Add", "Multiply", "Overwrite");
    private static final int MIN_V5_3_MAJOR = 5;
    private static final int MIN_V5_3_MINOR = 3;
    private static final int MIN_CDI_ARTMESH_PATCH = 5;

    private ExportContracts() {}

    static String requireBoundedKey(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(name + " must contain 1-" + MAX_KEY_LENGTH + " characters");
        }
        return requireKey(value, name);
    }

    static String requireKey(final String value, final String name) {
        if (value.length() > MAX_KEY_LENGTH || !KEY_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a lowercase config key");
        }
        return value;
    }

    static String requireReasonKey(final String value) {
        Objects.requireNonNull(value, "reasonKey");
        if (value.length() > MAX_KEY_LENGTH || !KEY_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("reasonKey must be a lowercase key");
        }
        return value;
    }

    // ---- Preflight Stages 5-10 (delegated from RuntimeExportPreflightEngine) ----

    static StageOutcome runPose3Stage(
            final CubismModel model,
            final ModelIndex index,
            final NativeExpressionPoseService expressionPose,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePose()) {
            return StageOutcome.skipped("Pose checks disabled by options.");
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
            return StageOutcome.skipped("No explicit or Original Workflow pose groups configured.");
        }

        final Set<String> seenAcrossGroups = new HashSet<>();
        for (int g = 0; g < groupsToCheck.size(); g++) {
            throwIfCancelled(cancelled);
            final String groupLabel = "PoseGroup[" + g + "]";
            for (final RuntimeAnimationExportSettings.PosePart part : groupsToCheck.get(g)) {
                throwIfCancelled(cancelled);
                final String partId = part.id();
                if (!index.partIds.contains(partId)) {
                    collector.error(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_UNRESOLVED_PART_REF",
                            groupLabel + " references unknown part '" + partId + "'.",
                            "Replace or remove missing part '" + partId + "' in " + groupLabel + ".");
                }
                if (!seenAcrossGroups.add(partId)) {
                    collector.error(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_DUPLICATE_PART_IN_GROUPS",
                            "Part '" + partId + "' appears in multiple pose groups.",
                            "Keep each mutually exclusive part in at most one pose group.");
                }
                for (final String linkId : part.link()) {
                    if (!index.partIds.contains(linkId)) {
                        collector.error(
                                RuntimeExportPreflightStage.POSE3,
                                linkId,
                                "part",
                                groupLabel,
                                "POSE3_UNRESOLVED_LINK_PART_REF",
                                "Pose part '" + partId + "' links unknown part '" + linkId + "'.",
                                "Update or remove missing linked part '" + linkId + "' on '" + partId + "'.",
                                List.of(partId, linkId));
                    }
                }
            }
        }

        runSchemaCheck(
                collector,
                RuntimeExportPreflightStage.POSE3,
                model.id().value(),
                "pose_group",
                animSettings.baseName(),
                "POSE3_SCHEMA_VALIDATION_FAILED",
                "Pose3 serialization/schema check failed: ",
                "Verify pose group part IDs and fade timings.",
                () -> {
                    final RuntimeAnimationExportSettings poseSettings = new RuntimeAnimationExportSettings(
                            animSettings.baseName(),
                            Set.of(RuntimeAnimationAssetKind.POSE3),
                            animSettings.fadeInTime(),
                            animSettings.fadeOutTime(),
                            List.of(),
                            groupsToCheck,
                            List.of());
                    RuntimeAnimationExporter.validatePose3Preflight(index.parts, poseSettings);
                });

        return StageOutcome.ran("Checked " + groupsToCheck.size() + " pose group(s).");
    }

    static StageOutcome runUserData3Stage(
            final CubismModel model,
            final ModelIndex index,
            final List<AnimationScene> scenes,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeUserData()) {
            return StageOutcome.skipped("UserData checks disabled by options.");
        }
        int checked = 0;

        for (final RuntimeAnimationExportSettings.UserDataEntry entry : animSettings.userData()) {
            throwIfCancelled(cancelled);
            checked++;
            if ("ArtMesh".equals(entry.target()) && !index.drawableIds.contains(entry.id())) {
                collector.error(
                        RuntimeExportPreflightStage.USERDATA3,
                        entry.id(),
                        "art_mesh",
                        entry.id(),
                        "USERDATA3_UNRESOLVED_TARGET_REF",
                        "UserData3 entry targets unknown ArtMesh '" + entry.id() + "'.",
                        "Remove the stale UserData3 entry or target an existing ArtMesh ID.");
            }
        }

        for (final RuntimeAnimationExportSettings.MotionUserDataEvent event : animSettings.motionUserData()) {
            throwIfCancelled(cancelled);
            checked++;
            if (!Double.isFinite(event.time()) || event.time() < 0.0) {
                collector.error(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_INVALID_MOTION_EVENT",
                        "Motion user-data event has invalid time (" + event.time() + ").",
                        "Use finite non-negative event timestamps.");
            }
        }

        final AnimationScene firstScene = scenes.isEmpty() ? null : scenes.get(0);
        if (checked > 0 || firstScene != null) {
            runSchemaCheck(
                    collector,
                    RuntimeExportPreflightStage.USERDATA3,
                    model.id().value(),
                    "userdata",
                    animSettings.baseName(),
                    "USERDATA3_SCHEMA_VALIDATION_FAILED",
                    "UserData3 serialization/schema check failed: ",
                    "Verify ArtMesh user data entries and scene markers.",
                    () -> RuntimeAnimationExporter.validateUserData3Preflight(
                            firstScene, index.drawables, animSettings));
            return StageOutcome.ran("Checked " + checked + " explicit user-data entry/entries.");
        }
        return StageOutcome.skipped("No user-data entries or animation scenes configured.");
    }

    static StageOutcome runFadeStage(
            final ModelIndex index,
            final List<SceneIndex> sceneIndices,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        int checked = 0;

        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeInTimes().entrySet()) {
            throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeInTime", index, collector);
        }
        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeOutTimes().entrySet()) {
            throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeOutTime", index, collector);
        }

        if (!sceneIndices.isEmpty()) {
            for (final SceneIndex sceneIndex : sceneIndices) {
                throwIfCancelled(cancelled);
                final AnimationScene scene = sceneIndex.scene;
                if (!Double.isFinite(scene.framesPerSecond()) || scene.framesPerSecond() <= 0.0) {
                    continue;
                }
                runSchemaCheck(
                        collector,
                        RuntimeExportPreflightStage.FADE,
                        scene.guid() == null ? "" : scene.guid(),
                        "animation_scene",
                        scene.name(),
                        "FADE_SCHEMA_VALIDATION_FAILED",
                        "Fade serialization/schema check failed for scene '" + scene.name() + "': ",
                        "Verify parameter fade times are finite and non-negative.",
                        () -> RuntimeAnimationExporter.validateFadePreflight(
                                sceneIndex.exportableAttributes, animSettings));
            }
            return StageOutcome.ran("Checked fade settings across " + sceneIndices.size() + " scene(s).");
        }
        if (checked == 0) {
            return StageOutcome.skipped("No animation scenes or parameter fade overrides configured.");
        }
        return StageOutcome.ran("Checked " + checked + " parameter fade override(s).");
    }

    private static void validateFadeParam(
            final String paramId,
            final Double time,
            final String field,
            final ModelIndex index,
            final IssueCollector collector) {
        final String safeId = paramId == null ? "" : paramId;
        final List<String> related = paramId == null ? List.of() : List.of(paramId);
        if (paramId == null || !index.parameterIds.contains(paramId)) {
            collector.error(
                    RuntimeExportPreflightStage.FADE,
                    safeId,
                    "parameter",
                    safeId,
                    "FADE_UNRESOLVED_PARAMETER_REF",
                    "Fade override '" + field + "' references unknown parameter '" + paramId + "'.",
                    "Remove or update the fade override for missing parameter '" + paramId + "'.",
                    related);
        }
        if (time == null || !Double.isFinite(time) || time < 0.0) {
            collector.error(
                    RuntimeExportPreflightStage.FADE,
                    safeId,
                    "parameter",
                    safeId,
                    "FADE_INVALID_TIME",
                    "Parameter '" + paramId + "' has invalid " + field + " (" + time + ").",
                    "Set a finite non-negative duration in seconds.",
                    related);
        }
    }

    static StageOutcome runCdi3Stage(
            final CubismModel model,
            final ModelIndex index,
            final String hostVersion,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeDisplayInfo()) {
            return StageOutcome.skipped("Display info (cdi3) checks disabled by options.");
        }
        final List<ParameterGroup> groups =
                safeList(() -> model.parameterGroups().all());
        for (final ParameterGroup group : groups) {
            throwIfCancelled(cancelled);
            final String groupId = group.id().value();
            final String groupName = group.name().orElse(groupId);
            for (final ParameterId paramId : safeList(group::parameterIds)) {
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
                && !isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, MIN_CDI_ARTMESH_PATCH)) {
            collector.modelError(
                    RuntimeExportPreflightStage.CDI3,
                    model,
                    "CDI3_ARTMESH_DISPLAY_INFO_UNSUPPORTED",
                    "ArtMesh display info in .cdi3.json requires Cubism Editor 5.3.05+ (host is " + hostVersion + ").",
                    "Disable includeArtMeshDisplayInfo or upgrade Cubism Editor to 5.3.05+.");
        }

        return StageOutcome.ran("Checked " + groups.size() + " parameter group(s) and display info settings.");
    }

    static StageOutcome runModel3Stage(
            final CubismModel model,
            final ModelIndex index,
            final OwHitAreaService owHitAreas,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        int hitAreaCount = 0;
        if (opts.includeHitAreas() && owHitAreas != null) {
            try {
                final List<OwHitAreaService.HitAreaSnapshot> hitAreas = owHitAreas.listHitAreas();
                hitAreaCount = hitAreas.size();
                for (final OwHitAreaService.HitAreaSnapshot hitArea : hitAreas) {
                    throwIfCancelled(cancelled);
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
            throwIfCancelled(cancelled);
            final String drawableId = drawable.id().value();
            final String drawableName = safeName(drawableId, drawable::name);
            for (final ArtMeshId maskId : safeList(drawable::maskIds)) {
                if (maskId == null || !index.drawableIds.contains(maskId.value())) {
                    final String missing = maskId == null ? "" : maskId.value();
                    collector.error(
                            RuntimeExportPreflightStage.MODEL3,
                            drawableId,
                            "art_mesh",
                            drawableName,
                            "MODEL3_UNRESOLVED_CLIP_MASK_REF",
                            "ArtMesh '" + drawableId + "' references unknown clipping mask ArtMesh '" + missing + "'.",
                            "Remove missing clipping mask '" + missing + "' from ArtMesh '" + drawableId + "'.",
                            missing.isEmpty() ? List.of(drawableId) : List.of(drawableId, missing));
                }
            }
        }

        return StageOutcome.ran("Checked " + hitAreaCount + " HitArea(s), effect groups, and " + index.drawables.size()
                + " drawable attachment(s).");
    }

    private static void checkEffectGroup(
            final List<ParameterId> ids,
            final String groupName,
            final ModelIndex index,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (ids == null) {
            return;
        }
        for (final ParameterId paramId : ids) {
            throwIfCancelled(cancelled);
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

    static StageOutcome runPhysics3Stage(
            final CubismModel model,
            final ModelIndex index,
            final PhysicsSimulatorService physicsSimulator,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePhysics()) {
            return StageOutcome.skipped("Physics checks disabled by options.");
        }
        final PhysicsSettings physics;
        try {
            physics = model.physicsSettings();
        } catch (UnsupportedOperationException unavailable) {
            return StageOutcome.skipped("Physics settings access is unavailable on this backend.");
        }
        if (physics == null) {
            return StageOutcome.skipped("No physics settings configured.");
        }

        final Integer fps = physics.settingFps();
        if (fps != null && fps <= 0) {
            collector.modelError(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model,
                    "PHYSICS3_INVALID_FPS",
                    "Physics settings FPS (" + fps + ") must be positive.",
                    "Set a positive physics FPS (e.g. 30 or 60) in Physics Settings.");
        }

        final List<PhysicsSettingsSource> sources = safeList(physics::sources);
        for (final PhysicsSettingsSource source : sources) {
            throwIfCancelled(cancelled);
            final String groupId = source.id() == null ? "" : source.id();
            final String groupName = source.name() == null ? groupId : source.name();
            for (final PhysicsSettings.InputBinding input : safeList(source::inputs)) {
                throwIfCancelled(cancelled);
                final String paramId = input.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_INPUT_PARAMETER",
                            "Physics group '" + groupName + "' reads unknown input parameter '" + paramId + "'.",
                            "Rebind or remove input parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
            }
            final int vertexCount = source.vertexCount();
            final List<PhysicsSettings.OutputBinding> outputs = safeList(source::outputs);
            for (final PhysicsSettings.OutputBinding output : outputs) {
                throwIfCancelled(cancelled);
                final String paramId = output.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_OUTPUT_PARAMETER",
                            "Physics group '" + groupName + "' drives unknown output parameter '" + paramId + "'.",
                            "Rebind or remove output parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
                if (vertexCount > 0 && output.vertexIndex() >= vertexCount) {
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_OUTPUT_VERTEX_OUT_OF_RANGE",
                            "Physics group '" + groupName + "' output '" + paramId + "' references vertex index "
                                    + output.vertexIndex() + " (vertex count is " + vertexCount + ").",
                            "Set output vertex index within [0, " + (vertexCount - 1) + "] or add pendulum vertices.",
                            List.of(groupId, paramId));
                }
            }
            if (source.enabled() && !outputs.isEmpty() && vertexCount < 2) {
                collector.warning(
                        RuntimeExportPreflightStage.PHYSICS3,
                        groupId,
                        "physics_group",
                        groupName,
                        "PHYSICS3_INSUFFICIENT_VERTICES",
                        "Enabled physics group '" + groupName + "' has outputs but fewer than 2 pendulum vertices.",
                        "Add at least 2 pendulum vertices to physics group '" + groupName + "'.",
                        List.of(groupId));
            }
        }

        if (!sources.isEmpty()
                && (physicsSimulator == null || physicsSimulator == PhysicsSimulatorService.unavailable())) {
            collector.warning(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "PHYSICS3_SIMULATOR_UNAVAILABLE",
                    "Native physics simulator service is unavailable; runtime physics3 export will rely on static settings.",
                    "Open Physics Settings in Cubism Editor if FPS-baked physics export is required.",
                    List.of(model.id().value()));
        }

        return StageOutcome.ran("Checked " + sources.size() + " physics group(s).");
    }

    static String computeSnapshotId(
            final String documentId, final CubismModel model, final List<AnimationScene> scenes) {
        final StringBuilder payload = new StringBuilder();
        payload.append("doc=").append(documentId == null ? "" : documentId);
        payload.append("|model=").append(model.id().value());
        payload.append("|scenes=");
        for (final AnimationScene scene : scenes) {
            payload.append(scene.guid() == null ? scene.name() : scene.guid()).append(',');
        }
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] hash = digest.digest(payload.toString().getBytes(StandardCharsets.UTF_8));
            return "preflight-" + HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException never) {
            return "preflight-" + Integer.toHexString(payload.toString().hashCode());
        }
    }

    // ---- Animation Export JSON Schema Validators (delegated from RuntimeAnimationExporter) ----

    static void validateMotion3(final Map<String, ?> root) {
        requireIntEquals(root, "Version", 3);
        final Map<?, ?> meta = requireObjectField(root, "Meta");
        requireNonNegativeNumber(meta, "Duration");
        final double fps = requireFiniteNumber(meta, "Fps");
        if (fps <= 0.0) {
            throw new IllegalArgumentException("motion3 Meta.Fps must be positive");
        }
        requireBooleanField(meta, "Loop");
        requireBooleanField(meta, "AreBeziersRestricted");
        if (meta.containsKey("FadeInTime")) {
            requireNonNegativeNumber(meta, "FadeInTime");
        }
        if (meta.containsKey("FadeOutTime")) {
            requireNonNegativeNumber(meta, "FadeOutTime");
        }
        final int curveCount = requireNonNegativeInt(meta, "CurveCount");
        requireNonNegativeInt(meta, "TotalSegmentCount");
        requireNonNegativeInt(meta, "TotalPointCount");
        final List<?> curves = requireListField(root, "Curves");
        if (curves.size() != curveCount) {
            throw new IllegalArgumentException("motion3 Meta.CurveCount does not match Curves length");
        }
        for (Object rawCurve : curves) {
            if (!(rawCurve instanceof Map<?, ?> curve)) {
                throw new IllegalArgumentException("motion3 curve entry must be an object");
            }
            requireNonBlankString(curve, "Target");
            requireNonBlankString(curve, "Id");
            if (curve.containsKey("FadeInTime")) {
                requireNonNegativeNumber(curve, "FadeInTime");
            }
            if (curve.containsKey("FadeOutTime")) {
                requireNonNegativeNumber(curve, "FadeOutTime");
            }
            final List<?> segments = requireListField(curve, "Segments");
            if (segments.size() < 2) {
                throw new IllegalArgumentException("motion3 curve Segments must contain at least initial time/value");
            }
            for (Object value : segments) {
                if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                    throw new IllegalArgumentException("motion3 curve Segments must contain only finite numbers");
                }
            }
        }
        if (root.containsKey("UserData")) {
            final List<?> userData = requireListField(root, "UserData");
            for (Object rawEntry : userData) {
                if (!(rawEntry instanceof Map<?, ?> entry)) {
                    throw new IllegalArgumentException("motion3 UserData entry must be an object");
                }
                requireFiniteNumber(entry, "Time");
                requireStringField(entry, "Value");
            }
        }
    }

    static void validateExp3(final Map<String, ?> root) {
        requireStringEquals(root, "Type", "Live2D Expression");
        if (root.containsKey("FadeInTime")) {
            requireNonNegativeNumber(root, "FadeInTime");
        }
        if (root.containsKey("FadeOutTime")) {
            requireNonNegativeNumber(root, "FadeOutTime");
        }
        final List<?> parameters = requireListField(root, "Parameters");
        for (Object rawParam : parameters) {
            if (!(rawParam instanceof Map<?, ?> param)) {
                throw new IllegalArgumentException("exp3 parameter entry must be an object");
            }
            requireNonBlankString(param, "Id");
            requireFiniteNumber(param, "Value");
            final String blend = requireNonBlankString(param, "Blend");
            if (!EXP3_BLENDS.contains(blend)) {
                throw new IllegalArgumentException("exp3 parameter Blend must be Add, Multiply, or Overwrite");
            }
        }
    }

    static void validatePose3(final Map<String, ?> root) {
        requireStringEquals(root, "Type", "Live2D Pose");
        if (root.containsKey("FadeInTime")) {
            requireNonNegativeNumber(root, "FadeInTime");
        }
        final List<?> groups = requireListField(root, "Groups");
        for (Object rawGroup : groups) {
            if (!(rawGroup instanceof List<?> group)) {
                throw new IllegalArgumentException("pose3 group must be an array");
            }
            for (Object rawPart : group) {
                if (!(rawPart instanceof Map<?, ?> part)) {
                    throw new IllegalArgumentException("pose3 part entry must be an object");
                }
                requireNonBlankString(part, "Id");
                final List<?> links = requireListField(part, "Link");
                for (Object link : links) {
                    if (!(link instanceof String text) || text.isBlank()) {
                        throw new IllegalArgumentException("pose3 Link entry must be a non-blank string");
                    }
                }
            }
        }
    }

    static void validateFade(final Map<String, ?> root) {
        requireIntEquals(root, "Version", 0);
        requireNonNegativeNumber(root, "FadeInTime");
        requireNonNegativeNumber(root, "FadeOutTime");
        final List<?> ids = requireListField(root, "ParameterIds");
        final List<?> fadeIns = requireListField(root, "ParameterFadeInTimes");
        final List<?> fadeOuts = requireListField(root, "ParameterFadeOutTimes");
        if (ids.size() != fadeIns.size() || ids.size() != fadeOuts.size()) {
            throw new IllegalArgumentException("fade parameter arrays must have matching lengths");
        }
        for (Object id : ids) {
            if (!(id instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("fade ParameterIds entry must be a non-blank string");
            }
        }
        for (Object value : fadeIns) {
            if (!(value instanceof Number number)
                    || !Double.isFinite(number.doubleValue())
                    || number.doubleValue() < 0) {
                throw new IllegalArgumentException("fade ParameterFadeInTimes must be finite and >= 0");
            }
        }
        for (Object value : fadeOuts) {
            if (!(value instanceof Number number)
                    || !Double.isFinite(number.doubleValue())
                    || number.doubleValue() < 0) {
                throw new IllegalArgumentException("fade ParameterFadeOutTimes must be finite and >= 0");
            }
        }
    }

    static void validateUserData3(final Map<String, ?> root) {
        requireIntEquals(root, "Version", 3);
        final Map<?, ?> meta = requireObjectField(root, "Meta");
        final int count = requireNonNegativeInt(meta, "UserDataCount");
        requireNonNegativeInt(meta, "TotalUserDataSize");
        final List<?> entries = requireListField(root, "UserData");
        if (entries.size() != count) {
            throw new IllegalArgumentException("userdata3 Meta.UserDataCount does not match UserData length");
        }
        for (Object rawEntry : entries) {
            if (!(rawEntry instanceof Map<?, ?> entry)) {
                throw new IllegalArgumentException("userdata3 entry must be an object");
            }
            requireNonBlankString(entry, "Target");
            requireNonBlankString(entry, "Id");
            requireStringField(entry, "Value");
        }
    }

    private static void requireIntEquals(final Map<?, ?> map, final String key, final int expected) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number) || number.doubleValue() != expected) {
            throw new IllegalArgumentException(key + " must equal " + expected);
        }
    }

    private static int requireNonNegativeInt(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.floor(number.doubleValue())
                || number.intValue() < 0) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return number.intValue();
    }

    private static double requireFiniteNumber(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return number.doubleValue();
    }

    private static void requireNonNegativeNumber(final Map<?, ?> map, final String key) {
        if (requireFiniteNumber(map, key) < 0.0) {
            throw new IllegalArgumentException(key + " must be >= 0");
        }
    }

    private static void requireBooleanField(final Map<?, ?> map, final String key) {
        if (!(map.get(key) instanceof Boolean)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
    }

    private static void requireStringEquals(final Map<?, ?> map, final String key, final String expected) {
        if (!expected.equals(map.get(key))) {
            throw new IllegalArgumentException(key + " must equal " + expected);
        }
    }

    private static String requireStringField(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        return text;
    }

    private static String requireNonBlankString(final Map<?, ?> map, final String key) {
        final String text = requireStringField(map, key);
        if (text.isBlank()) {
            throw new IllegalArgumentException(key + " must not be blank");
        }
        return text;
    }

    private static Map<?, ?> requireObjectField(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Map<?, ?> obj)) {
            throw new IllegalArgumentException(key + " must be an object");
        }
        return obj;
    }

    private static List<?> requireListField(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(key + " must be an array");
        }
        return list;
    }
}
