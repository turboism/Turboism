package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Pure deterministic exporter and schema validator for Cubism runtime animation assets
 * ({@code .motion3.json}, {@code .exp3.json}, {@code .pose3.json}, {@code .fade.json}, and
 * {@code .userdata3.json}).
 */
@CubismEditor
public final class RuntimeAnimationExporter {

    private static final int MOTION3_LINEAR = 0;
    private static final int MOTION3_BEZIER = 1;
    private static final int MOTION3_STEP = 2;
    private static final int MOTION3_INVERSE_STEP = 3;
    private static final String EXP3_DEFAULT_BLEND = "Overwrite";
    private static final Set<String> EXP3_BLENDS = Set.of("Add", "Multiply", EXP3_DEFAULT_BLEND);
    private static final int MAX_JSON_NESTING_DEPTH = 64;

    private RuntimeAnimationExporter() {}

    /**
     * Exports and validates every asset kind requested by {@code settings} for {@code scene}.
     *
     * @param scene source animation scene
     * @param settings export configuration and selected asset kinds
     * @return immutable list of validated runtime animation assets in canonical kind order
     */
    public static List<RuntimeAnimationAsset> export(
            final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        return export(scene, null, settings);
    }

    /**
     * Exports and validates every asset kind requested by {@code settings} for {@code scene} and
     * optional {@code model} metadata (used to derive {@code .pose3.json} part groups and
     * {@code .userdata3.json} ArtMesh user data when caller overrides are empty).
     *
     * @param scene source animation scene
     * @param model optional active model providing part hierarchy and drawable user data
     * @param settings export configuration and selected asset kinds
     * @return immutable list of validated runtime animation assets in canonical kind order
     */
    public static List<RuntimeAnimationAsset> export(
            final AnimationScene scene, final CubismModel model, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final List<RuntimeAnimationAsset> assets = new ArrayList<>();
        for (RuntimeAnimationAssetKind kind : RuntimeAnimationAssetKind.values()) {
            if (!settings.kinds().contains(kind)) {
                continue;
            }
            final String json =
                    switch (kind) {
                        case MOTION3 -> exportMotion3Json(scene, settings);
                        case EXP3 -> exportExp3Json(scene, settings);
                        case POSE3 -> exportPose3Json(model, settings);
                        case FADE -> exportFadeJson(scene, settings);
                        case USERDATA3 -> exportUserData3Json(scene, model, settings);
                    };
            assets.add(new RuntimeAnimationAsset(settings.baseName() + kind.suffix(), kind, json));
        }
        return List.copyOf(assets);
    }

    /**
     * Serializes {@code scene} as a validated Cubism Motion3 ({@code .motion3.json}) document.
     *
     * @param scene the scene
     * @param settings the settings
     * @return the export motion 3 JSON
     */
    public static String exportMotion3Json(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final SceneTrackData trackData =
                collectSceneTrackData(scene.tracks(), settings.motionUserData().isEmpty());
        final Map<String, Object> root =
                buildMotion3Document(scene, trackData.attributes(), trackData.userDataEvents(), settings);
        validateStructured(RuntimeAnimationAssetKind.MOTION3, root);
        return Json.stringify(root);
    }

    static void validateMotion3Preflight(
            final AnimationScene scene,
            final List<ExportableAttribute> attributes,
            final List<Map.Entry<Integer, String>> trackUserDataEvents,
            final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(trackUserDataEvents, "trackUserDataEvents");
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root = buildMotion3Document(scene, attributes, trackUserDataEvents, settings);
        validateStructured(RuntimeAnimationAssetKind.MOTION3, root);
    }

    private static Map<String, Object> buildMotion3Document(
            final AnimationScene scene,
            final List<ExportableAttribute> attributes,
            final List<Map.Entry<Integer, String>> trackUserDataEvents,
            final RuntimeAnimationExportSettings settings) {
        final double fps = scene.framesPerSecond();
        if (!Double.isFinite(fps) || fps <= 0.0) {
            throw new IllegalArgumentException("scene framesPerSecond must be finite and positive");
        }
        final int startFrame = scene.startFrame();
        final double duration = Math.max(0.0, scene.durationFrames() / fps);
        final boolean restrictBeziers = settings.areBeziersRestricted();
        final List<Map<String, Object>> curves = new ArrayList<>();
        int totalSegments = 0;
        int totalPoints = 0;
        for (ExportableAttribute entry : attributes) {
            final AnimationAttribute attribute = entry.attribute();
            final int trackStartFrame = entry.trackStartFrame();
            if (attribute.kind() != AnimationAttributeKind.FLOAT
                    && attribute.kind() != AnimationAttributeKind.INTEGER) {
                continue;
            }
            final List<AnimationKeyframe> keys = sortedScalarKeyframes(entry);
            if (keys.isEmpty()) {
                continue;
            }
            final List<Object> segments = new ArrayList<>();
            final AnimationKeyframe first = keys.get(0);
            segments.add(frameToTime(first.frame() + trackStartFrame, startFrame, fps));
            segments.add(first.value().orElseThrow());
            totalPoints++;
            for (int i = 0; i < keys.size() - 1; i++) {
                final AnimationKeyframe current = keys.get(i);
                final AnimationKeyframe next = keys.get(i + 1);
                final double t0 = frameToTime(current.frame() + trackStartFrame, startFrame, fps);
                final double v0 = current.value().orElseThrow();
                final double t1 = frameToTime(next.frame() + trackStartFrame, startFrame, fps);
                final double v1 = next.value().orElseThrow();
                final AnimationCurveType curveType = current.curveType().orElse(scene.defaultCurveType());
                switch (curveType) {
                    case BEZIER, SMOOTH -> {
                        final AnimationBezierHandle out = current.outHandle().orElse(null);
                        final AnimationBezierHandle in = next.inHandle().orElse(null);
                        double c1t = out != null
                                ? frameToTime(out.frame() + trackStartFrame, startFrame, fps)
                                : t0 + (t1 - t0) / 3.0;
                        final double c1v = out != null
                                ? out.value()
                                : (curveType == AnimationCurveType.SMOOTH ? v0 : v0 + (v1 - v0) / 3.0);
                        double c2t = in != null
                                ? frameToTime(in.frame() + trackStartFrame, startFrame, fps)
                                : t0 + 2.0 * (t1 - t0) / 3.0;
                        final double c2v = in != null
                                ? in.value()
                                : (curveType == AnimationCurveType.SMOOTH ? v1 : v0 + 2.0 * (v1 - v0) / 3.0);
                        if (restrictBeziers) {
                            c1t = clamp(c1t, t0, t1);
                            c2t = clamp(c2t, t0, t1);
                        }
                        segments.add(MOTION3_BEZIER);
                        segments.add(c1t);
                        segments.add(c1v);
                        segments.add(c2t);
                        segments.add(c2v);
                        segments.add(t1);
                        segments.add(v1);
                        totalSegments++;
                        totalPoints += 3;
                    }
                    case STEP -> {
                        segments.add(MOTION3_STEP);
                        segments.add(t1);
                        segments.add(v1);
                        totalSegments++;
                        totalPoints++;
                    }
                    case INVERSE_STEP -> {
                        segments.add(MOTION3_INVERSE_STEP);
                        segments.add(t1);
                        segments.add(v1);
                        totalSegments++;
                        totalPoints++;
                    }
                    case LINEAR -> {
                        segments.add(MOTION3_LINEAR);
                        segments.add(t1);
                        segments.add(v1);
                        totalSegments++;
                        totalPoints++;
                    }
                }
            }
            final String target;
            final String id;
            if (attribute.parameterId().isPresent()) {
                target = "Parameter";
                id = attribute.parameterId().orElseThrow().value();
            } else if (attribute.partId().isPresent()) {
                target = "PartOpacity";
                id = attribute.partId().orElseThrow().value();
            } else {
                target = "Model";
                id = attribute.id();
            }
            final Map<String, Object> curve = new LinkedHashMap<>();
            curve.put("Target", target);
            curve.put("Id", id);
            resolveParameterFadeTime(id, attribute, settings.parameterFadeInTimes(), true)
                    .ifPresent(value -> curve.put("FadeInTime", value));
            resolveParameterFadeTime(id, attribute, settings.parameterFadeOutTimes(), false)
                    .ifPresent(value -> curve.put("FadeOutTime", value));
            curve.put("Segments", segments);
            curves.add(curve);
        }

        final List<Map<String, Object>> userData = new ArrayList<>();
        int totalUserDataSize = 0;
        if (!settings.motionUserData().isEmpty()) {
            final List<RuntimeAnimationExportSettings.MotionUserDataEvent> sortedEvents =
                    settings.motionUserData().stream()
                            .sorted(Comparator.comparingDouble(
                                    RuntimeAnimationExportSettings.MotionUserDataEvent::time))
                            .toList();
            for (RuntimeAnimationExportSettings.MotionUserDataEvent event : sortedEvents) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Time", event.time());
                item.put("Value", event.value());
                userData.add(item);
                totalUserDataSize += event.value().length();
            }
        } else {
            for (Map.Entry<Integer, String> entry : trackUserDataEvents) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Time", frameToTime(entry.getKey(), startFrame, fps));
                item.put("Value", entry.getValue());
                userData.add(item);
                totalUserDataSize += entry.getValue().length();
            }
        }

        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("Duration", duration);
        meta.put("Fps", fps);
        meta.put("Loop", scene.loopMotion());
        meta.put("AreBeziersRestricted", restrictBeziers);
        meta.put("FadeInTime", settings.fadeInTime());
        meta.put("FadeOutTime", settings.fadeOutTime());
        meta.put("CurveCount", curves.size());
        meta.put("TotalSegmentCount", totalSegments);
        meta.put("TotalPointCount", totalPoints);
        meta.put("UserDataCount", userData.size());
        meta.put("TotalUserDataSize", totalUserDataSize);

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Version", 3);
        root.put("Meta", meta);
        root.put("Curves", curves);
        if (!userData.isEmpty()) {
            root.put("UserData", userData);
        }
        return root;
    }

    /**
     * Serializes a validated Cubism Expression3 ({@code .exp3.json}) document.
     *
     * @param scene the scene
     * @param settings the settings
     * @return the export exp 3 JSON
     */
    public static String exportExp3Json(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final List<ExportableAttribute> attributes =
                settings.expressionParameters().isEmpty()
                        ? collectSceneTrackData(scene.tracks(), false).attributes()
                        : List.of();
        final Map<String, Object> root = buildExp3Document(scene, attributes, settings);
        validateStructured(RuntimeAnimationAssetKind.EXP3, root);
        return Json.stringify(root);
    }

    static void validateExp3Preflight(
            final AnimationScene scene,
            final List<ExportableAttribute> attributes,
            final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root = buildExp3Document(scene, attributes, settings);
        validateStructured(RuntimeAnimationAssetKind.EXP3, root);
    }

    private static Map<String, Object> buildExp3Document(
            final AnimationScene scene,
            final List<ExportableAttribute> attributes,
            final RuntimeAnimationExportSettings settings) {
        final List<Map<String, Object>> parameters = new ArrayList<>();
        if (!settings.expressionParameters().isEmpty()) {
            appendExplicitExpressionParameters(settings.expressionParameters(), parameters);
        } else {
            final int sampleFrame = scene.playheadFrame();
            final AnimationCurveType defaultCurveType = scene.defaultCurveType();
            final boolean restrictBeziers = settings.areBeziersRestricted();
            final Set<String> seen = new LinkedHashSet<>();
            for (ExportableAttribute entry : attributes) {
                final AnimationAttribute attribute = entry.attribute();
                if (attribute.parameterId().isEmpty()) {
                    continue;
                }
                final String paramId = attribute.parameterId().orElseThrow().value();
                if (!seen.add(paramId)) {
                    continue;
                }
                final List<AnimationKeyframe> keys = sortedScalarKeyframes(entry);
                if (keys.isEmpty()) {
                    continue;
                }
                final double value =
                        evaluateCurve(keys, sampleFrame - entry.trackStartFrame(), defaultCurveType, restrictBeziers);
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", paramId);
                item.put("Value", value);
                item.put("Blend", EXP3_DEFAULT_BLEND);
                parameters.add(item);
            }
        }
        return buildExp3Root(parameters, settings.fadeInTime(), settings.fadeOutTime());
    }

    /**
     * Serializes a validated Cubism Expression3 ({@code .exp3.json}) document directly from a
     * {@link CubismModel} without requiring an {@link AnimationScene}.
     *
     * <p>When {@code settings.expressionParameters()} is empty and {@code model} is non-null,
     * current values of {@code model.parameters()} are captured with {@code "Overwrite"} blending.</p>
     *
     * @param model optional active Cubism model used to snapshot parameters when explicit parameters are empty
     * @param settings export settings controlling expression parameters and fade timings
     * @return validated {@code .exp3.json} document text
     */
    public static String exportExp3Json(final CubismModel model, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final List<Parameter> modelParameters = settings.expressionParameters().isEmpty() && model != null
                ? model.parameters().all()
                : List.of();
        final Map<String, Object> root = buildExp3Document(modelParameters, settings);
        validateStructured(RuntimeAnimationAssetKind.EXP3, root);
        return Json.stringify(root);
    }

    static void validateExp3Preflight(
            final List<Parameter> modelParameters, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root =
                buildExp3Document(modelParameters == null ? List.of() : modelParameters, settings);
        validateStructured(RuntimeAnimationAssetKind.EXP3, root);
    }

    private static Map<String, Object> buildExp3Document(
            final List<Parameter> modelParameters, final RuntimeAnimationExportSettings settings) {
        final List<Map<String, Object>> parameters = new ArrayList<>();
        if (!settings.expressionParameters().isEmpty()) {
            appendExplicitExpressionParameters(settings.expressionParameters(), parameters);
        } else if (!modelParameters.isEmpty()) {
            final Set<String> seen = new LinkedHashSet<>();
            for (Parameter parameter : modelParameters) {
                final String paramId = parameter.id().value();
                if (!seen.add(paramId)) {
                    continue;
                }
                final double value = parameter.getValue();
                if (!Double.isFinite(value)) {
                    continue;
                }
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", paramId);
                item.put("Value", value);
                item.put("Blend", EXP3_DEFAULT_BLEND);
                parameters.add(item);
            }
        }
        return buildExp3Root(parameters, settings.fadeInTime(), settings.fadeOutTime());
    }

    private static void appendExplicitExpressionParameters(
            final List<RuntimeAnimationExportSettings.ExpressionParameter> source,
            final List<Map<String, Object>> target) {
        for (RuntimeAnimationExportSettings.ExpressionParameter param : source) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("Id", param.id());
            item.put("Value", param.value());
            item.put("Blend", param.blend());
            target.add(item);
        }
    }

    private static Map<String, Object> buildExp3Root(
            final List<Map<String, Object>> parameters, final double fadeInTime, final double fadeOutTime) {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Type", "Live2D Expression");
        root.put("FadeInTime", fadeInTime);
        root.put("FadeOutTime", fadeOutTime);
        root.put("Parameters", parameters);
        return root;
    }

    /**
     * Serializes a validated Cubism Pose3 ({@code .pose3.json}) document.
     *
     * @param settings the settings
     * @return the export pose 3 JSON
     */
    public static String exportPose3Json(final RuntimeAnimationExportSettings settings) {
        return exportPose3Json(null, settings);
    }

    /**
     * Serializes a validated Cubism Pose3 ({@code .pose3.json}) document, deriving part groups
     * from {@code model} part metadata when {@code settings.poseGroups()} is empty.
     *
     * @param model optional active Cubism model used to derive pose groups when explicit groups are empty
     * @param settings export settings controlling pose groups and fade timing
     * @return validated {@code .pose3.json} document text
     */
    public static String exportPose3Json(final CubismModel model, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final List<Part> modelParts =
                settings.poseGroups().isEmpty() && model != null ? model.parts().all() : List.of();
        final Map<String, Object> root = buildPose3Document(modelParts, settings);
        validateStructured(RuntimeAnimationAssetKind.POSE3, root);
        return Json.stringify(root);
    }

    static void validatePose3Preflight(final List<Part> modelParts, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root = buildPose3Document(modelParts == null ? List.of() : modelParts, settings);
        validateStructured(RuntimeAnimationAssetKind.POSE3, root);
    }

    private static Map<String, Object> buildPose3Document(
            final List<Part> modelParts, final RuntimeAnimationExportSettings settings) {
        final List<List<RuntimeAnimationExportSettings.PosePart>> resolvedGroups =
                !settings.poseGroups().isEmpty() ? settings.poseGroups() : derivePoseGroups(modelParts);
        final List<List<Map<String, Object>>> groups = new ArrayList<>();
        for (List<RuntimeAnimationExportSettings.PosePart> group : resolvedGroups) {
            final List<Map<String, Object>> serializedGroup = new ArrayList<>();
            for (RuntimeAnimationExportSettings.PosePart part : group) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", part.id());
                item.put("Link", part.link());
                serializedGroup.add(item);
            }
            groups.add(serializedGroup);
        }
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Type", "Live2D Pose");
        root.put("FadeInTime", settings.fadeInTime());
        root.put("Groups", groups);
        return root;
    }

    /**
     * Serializes a validated Cubism Motion Fade ({@code .fade.json}) document.
     *
     * @param scene the scene
     * @param settings the settings
     * @return the export fade JSON
     */
    public static String exportFadeJson(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final List<ExportableAttribute> attributes =
                collectSceneTrackData(scene.tracks(), false).attributes();
        final Map<String, Object> root = buildFadeDocument(attributes, settings);
        validateStructured(RuntimeAnimationAssetKind.FADE, root);
        return Json.stringify(root);
    }

    static void validateFadePreflight(
            final List<ExportableAttribute> attributes, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root = buildFadeDocument(attributes, settings);
        validateStructured(RuntimeAnimationAssetKind.FADE, root);
    }

    private static Map<String, Object> buildFadeDocument(
            final List<ExportableAttribute> attributes, final RuntimeAnimationExportSettings settings) {
        final Map<String, AnimationAttribute> parameterAttributes = new LinkedHashMap<>();
        for (ExportableAttribute entry : attributes) {
            entry.attribute()
                    .parameterId()
                    .ifPresent(id -> parameterAttributes.putIfAbsent(id.value(), entry.attribute()));
        }
        final List<String> ids = List.copyOf(parameterAttributes.keySet());
        final List<Double> fadeIns = new ArrayList<>(ids.size());
        final List<Double> fadeOuts = new ArrayList<>(ids.size());
        for (String id : ids) {
            final AnimationAttribute attribute = parameterAttributes.get(id);
            final double fadeIn = resolveParameterFadeTime(id, attribute, settings.parameterFadeInTimes(), true)
                    .orElse(settings.fadeInTime());
            final double fadeOut = resolveParameterFadeTime(id, attribute, settings.parameterFadeOutTimes(), false)
                    .orElse(settings.fadeOutTime());
            fadeIns.add(fadeIn);
            fadeOuts.add(fadeOut);
        }
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Version", 0);
        root.put("FadeInTime", settings.fadeInTime());
        root.put("FadeOutTime", settings.fadeOutTime());
        root.put("ParameterIds", ids);
        root.put("ParameterFadeInTimes", fadeIns);
        root.put("ParameterFadeOutTimes", fadeOuts);
        return root;
    }

    private static OptionalDouble resolveParameterFadeTime(
            final String id,
            final AnimationAttribute attribute,
            final Map<String, Double> overrides,
            final boolean fadeIn) {
        final Double explicit = overrides.get(id);
        if (explicit != null) {
            return OptionalDouble.of(explicit);
        }
        final OptionalInt nativeMillis = fadeIn ? attribute.fadeInMillis() : attribute.fadeOutMillis();
        if (nativeMillis.isPresent()) {
            return OptionalDouble.of(nativeMillis.getAsInt() / 1000.0);
        }
        return OptionalDouble.empty();
    }

    /**
     * Serializes a validated Cubism UserData3 ({@code .userdata3.json}) document.
     *
     * @param scene the scene
     * @param settings the settings
     * @return the export user data 3 JSON
     */
    public static String exportUserData3Json(
            final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        return exportUserData3Json(scene, null, settings);
    }

    /**
     * Serializes a validated Cubism UserData3 ({@code .userdata3.json}) document, reading ArtMesh
     * user data from {@code model.drawables()} when {@code settings.userData()} is empty.
     *
     * @param scene source animation scene
     * @param model optional active Cubism model used to derive drawable user data when explicit entries are empty
     * @param settings export settings controlling explicit user data entries
     * @return validated {@code .userdata3.json} document text
     */
    public static String exportUserData3Json(
            final AnimationScene scene, final CubismModel model, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final List<Drawable> drawables = settings.userData().isEmpty() && model != null
                ? model.drawables().all()
                : List.of();
        final Map<String, Object> root = buildUserData3Document(drawables, settings);
        validateStructured(RuntimeAnimationAssetKind.USERDATA3, root);
        return Json.stringify(root);
    }

    static void validateUserData3Preflight(
            final AnimationScene scene, final List<Drawable> drawables, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final Map<String, Object> root = buildUserData3Document(drawables == null ? List.of() : drawables, settings);
        validateStructured(RuntimeAnimationAssetKind.USERDATA3, root);
    }

    private static Map<String, Object> buildUserData3Document(
            final List<Drawable> drawables, final RuntimeAnimationExportSettings settings) {
        final List<Map<String, Object>> entries = new ArrayList<>();
        int totalSize = 0;
        if (!settings.userData().isEmpty()) {
            for (RuntimeAnimationExportSettings.UserDataEntry entry : settings.userData()) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Target", entry.target());
                item.put("Id", entry.id());
                item.put("Value", entry.value());
                entries.add(item);
                totalSize += entry.value().length();
            }
        } else if (!drawables.isEmpty()) {
            for (Drawable drawable : drawables) {
                final String text;
                try {
                    text = drawable.userData();
                } catch (UnsupportedOperationException unavailable) {
                    continue;
                }
                if (text == null || text.isEmpty()) {
                    continue;
                }
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Target", "ArtMesh");
                item.put("Id", drawable.id().value());
                item.put("Value", text);
                entries.add(item);
                totalSize += text.length();
            }
        }
        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("UserDataCount", entries.size());
        meta.put("TotalUserDataSize", totalSize);

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Version", 3);
        root.put("Meta", meta);
        root.put("UserData", entries);
        return root;
    }

    /**
     * Strictly validates {@code jsonContent} against the Cubism runtime schema for {@code kind}.
     *
     * @param kind expected runtime asset kind
     * @param jsonContent JSON text to validate
     * @throws IllegalArgumentException when parsing or schema validation fails
     */
    public static void validate(final RuntimeAnimationAssetKind kind, final String jsonContent) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(jsonContent, "jsonContent");
        final Map<String, ?> root = Json.parseObject(jsonContent);
        validateDocument(kind, root);
    }

    static void validateStructured(final RuntimeAnimationAssetKind kind, final Map<String, ?> root) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(root, "root");
        validateJsonEncodable(root, 1);
        validateDocument(kind, root);
    }

    private static void validateDocument(final RuntimeAnimationAssetKind kind, final Map<String, ?> root) {
        switch (kind) {
            case MOTION3 -> validateMotion3(root);
            case EXP3 -> validateExp3(root);
            case POSE3 -> validatePose3(root);
            case FADE -> validateFade(root);
            case USERDATA3 -> validateUserData3(root);
        }
    }

    private static void validateJsonEncodable(final Object value, final int depth) {
        if (depth > MAX_JSON_NESTING_DEPTH) {
            throw new IllegalArgumentException("JSON nesting exceeds " + MAX_JSON_NESTING_DEPTH + " levels");
        }
        if (value == null || value instanceof Boolean) {
            return;
        }
        if (value instanceof String text) {
            validateJsonString(text);
            return;
        }
        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof BigDecimal) {
            return;
        }
        if (value instanceof Float number) {
            if (!Float.isFinite(number)) {
                throw new IllegalArgumentException("JSON number must be finite");
            }
            return;
        }
        if (value instanceof Double number) {
            if (!Double.isFinite(number)) {
                throw new IllegalArgumentException("JSON number must be finite");
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("JSON object keys must be strings");
                }
                validateJsonString(key);
                validateJsonEncodable(entry.getValue(), depth + 1);
            }
            return;
        }
        if (value instanceof Iterable<?> values) {
            for (Object item : values) {
                validateJsonEncodable(item, depth + 1);
            }
            return;
        }
        if (value instanceof Object[] values) {
            for (Object item : values) {
                validateJsonEncodable(item, depth + 1);
            }
            return;
        }
        throw new IllegalArgumentException(
                "Unsupported JSON value type: " + value.getClass().getName());
    }

    private static void validateJsonString(final String value) {
        final int length = value.length();
        for (int offset = 0; offset < length; offset++) {
            final char unit = value.charAt(offset);
            if (Character.isHighSurrogate(unit)) {
                if (offset + 1 >= length || !Character.isLowSurrogate(value.charAt(offset + 1))) {
                    throw new IllegalArgumentException("unpaired high surrogate in JSON string");
                }
                offset++;
            } else if (Character.isLowSurrogate(unit)) {
                throw new IllegalArgumentException("unpaired low surrogate in JSON string");
            }
        }
    }

    private static void validateMotion3(final Map<String, ?> root) {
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

    private static void validateExp3(final Map<String, ?> root) {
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

    private static void validatePose3(final Map<String, ?> root) {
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

    private static void validateFade(final Map<String, ?> root) {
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

    private static void validateUserData3(final Map<String, ?> root) {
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

    record ExportableAttribute(AnimationAttribute attribute, int trackStartFrame, List<AnimationKeyframe> keyframes) {
        ExportableAttribute(final AnimationAttribute attribute, final int trackStartFrame) {
            this(attribute, trackStartFrame, null);
        }
    }

    private record SceneTrackData(
            List<ExportableAttribute> attributes, List<Map.Entry<Integer, String>> userDataEvents) {}

    private static List<AnimationKeyframe> sortedScalarKeyframes(final ExportableAttribute entry) {
        final List<AnimationKeyframe> raw = entry.keyframes() != null
                ? entry.keyframes()
                : entry.attribute().keyframes();
        if (raw.isEmpty()) {
            return List.of();
        }
        final List<AnimationKeyframe> keys = new ArrayList<>(raw.size());
        boolean sorted = true;
        int prevFrame = Integer.MIN_VALUE;
        boolean hasPrev = false;
        for (AnimationKeyframe key : raw) {
            if (key.value().isEmpty()) {
                continue;
            }
            final int frame = key.frame();
            if (hasPrev && frame < prevFrame) {
                sorted = false;
            }
            prevFrame = frame;
            hasPrev = true;
            keys.add(key);
        }
        if (!sorted && keys.size() > 1) {
            keys.sort(Comparator.comparingInt(AnimationKeyframe::frame));
        }
        return keys;
    }

    private static SceneTrackData collectSceneTrackData(
            final List<AnimationTrack> tracks, final boolean collectUserData) {
        final List<ExportableAttribute> attributes = new ArrayList<>();
        final List<Map.Entry<Integer, String>> userDataEvents = collectUserData ? new ArrayList<>() : List.of();
        for (AnimationTrack track : tracks) {
            collectTrackDataRecursive(track, attributes, collectUserData ? userDataEvents : null);
        }
        if (collectUserData && userDataEvents.size() > 1) {
            userDataEvents.sort(Map.Entry.comparingByKey());
        }
        return new SceneTrackData(attributes, userDataEvents);
    }

    private static void collectTrackDataRecursive(
            final AnimationTrack track,
            final List<ExportableAttribute> attributes,
            final List<Map.Entry<Integer, String>> userDataEvents) {
        if (!track.visible() || track.muted()) {
            return;
        }
        final int trackStartFrame = track.startFrame();
        for (AnimationAttribute attribute : track.attributes()) {
            if (attribute.active()) {
                attributes.add(new ExportableAttribute(attribute, trackStartFrame));
            }
        }
        if (userDataEvents != null) {
            for (Map.Entry<Integer, String> entry : track.userDataEvents().entrySet()) {
                userDataEvents.add(Map.entry(entry.getKey() + trackStartFrame, entry.getValue()));
            }
        }
        for (AnimationTrack child : track.children()) {
            collectTrackDataRecursive(child, attributes, userDataEvents);
        }
    }

    private static List<List<RuntimeAnimationExportSettings.PosePart>> derivePoseGroups(final List<Part> parts) {
        if (parts == null || parts.isEmpty()) {
            return List.of();
        }
        final Map<String, List<Part>> byParent = new LinkedHashMap<>();
        final String rootKey = "";
        for (Part part : parts) {
            Optional<PartId> parentId;
            try {
                parentId = part.parentId();
            } catch (UnsupportedOperationException unavailable) {
                parentId = Optional.empty();
            }
            final String key = parentId.map(PartId::value).orElse(rootKey);
            byParent.computeIfAbsent(key, ignored -> new ArrayList<>()).add(part);
        }
        final List<List<RuntimeAnimationExportSettings.PosePart>> groups = new ArrayList<>();
        for (List<Part> siblings : byParent.values()) {
            if (siblings.size() < 2) {
                continue;
            }
            final List<RuntimeAnimationExportSettings.PosePart> group = new ArrayList<>(siblings.size());
            for (Part sibling : siblings) {
                List<String> linked;
                try {
                    linked = sibling.childIds().stream().map(PartId::value).toList();
                } catch (UnsupportedOperationException unavailable) {
                    linked = List.of();
                }
                group.add(
                        new RuntimeAnimationExportSettings.PosePart(sibling.id().value(), linked));
            }
            groups.add(List.copyOf(group));
        }
        return List.copyOf(groups);
    }

    private static double evaluateCurve(
            final List<AnimationKeyframe> keys,
            final double sampleFrame,
            final AnimationCurveType defaultCurveType,
            final boolean restrictBeziers) {
        final AnimationKeyframe first = keys.get(0);
        if (sampleFrame <= first.frame()) {
            return first.value().orElseThrow();
        }
        final AnimationKeyframe last = keys.get(keys.size() - 1);
        if (sampleFrame >= last.frame()) {
            return last.value().orElseThrow();
        }
        for (int i = 0; i < keys.size() - 1; i++) {
            final AnimationKeyframe k0 = keys.get(i);
            final AnimationKeyframe k1 = keys.get(i + 1);
            if (sampleFrame < k0.frame() || sampleFrame > k1.frame()) {
                continue;
            }
            final double f0 = k0.frame();
            final double v0 = k0.value().orElseThrow();
            final double f1 = k1.frame();
            final double v1 = k1.value().orElseThrow();
            if (sampleFrame == f0 || f1 == f0) {
                return v0;
            }
            if (sampleFrame == f1) {
                return v1;
            }
            final double u = (sampleFrame - f0) / (f1 - f0);
            final AnimationCurveType type = k0.curveType().orElse(defaultCurveType);
            return switch (type) {
                case LINEAR -> v0 + (v1 - v0) * u;
                case STEP -> v0;
                case INVERSE_STEP -> v1;
                case SMOOTH -> {
                    final AnimationBezierHandle out = k0.outHandle().orElse(null);
                    final AnimationBezierHandle in = k1.inHandle().orElse(null);
                    if (out == null && in == null) {
                        yield v0 + (v1 - v0) * (3.0 * u * u - 2.0 * u * u * u);
                    }
                    double c1f = out != null ? out.frame() : f0 + (f1 - f0) / 3.0;
                    final double c1v = out != null ? out.value() : v0;
                    double c2f = in != null ? in.frame() : f0 + 2.0 * (f1 - f0) / 3.0;
                    final double c2v = in != null ? in.value() : v1;
                    if (restrictBeziers) {
                        c1f = clamp(c1f, f0, f1);
                        c2f = clamp(c2f, f0, f1);
                    }
                    yield evaluateCubicBezier(f0, v0, c1f, c1v, c2f, c2v, f1, v1, sampleFrame);
                }
                case BEZIER -> {
                    final AnimationBezierHandle out = k0.outHandle().orElse(null);
                    final AnimationBezierHandle in = k1.inHandle().orElse(null);
                    double c1f = out != null ? out.frame() : f0 + (f1 - f0) / 3.0;
                    final double c1v = out != null ? out.value() : v0 + (v1 - v0) / 3.0;
                    double c2f = in != null ? in.frame() : f0 + 2.0 * (f1 - f0) / 3.0;
                    final double c2v = in != null ? in.value() : v0 + 2.0 * (v1 - v0) / 3.0;
                    if (restrictBeziers) {
                        c1f = clamp(c1f, f0, f1);
                        c2f = clamp(c2f, f0, f1);
                    }
                    yield evaluateCubicBezier(f0, v0, c1f, c1v, c2f, c2v, f1, v1, sampleFrame);
                }
            };
        }
        return last.value().orElseThrow();
    }

    private static double evaluateCubicBezier(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double x3,
            final double y3,
            final double targetX) {
        double lo = 0.0;
        double hi = 1.0;
        double t = (targetX - x0) / (x3 - x0);
        for (int iter = 0; iter < 12; iter++) {
            final double x = cubicBezier1D(x0, x1, x2, x3, t);
            final double err = x - targetX;
            if (Math.abs(err) <= 1e-9) {
                return cubicBezier1D(y0, y1, y2, y3, t);
            }
            if (err < 0.0) {
                lo = t;
            } else {
                hi = t;
            }
            final double dx = cubicBezierDerivative1D(x0, x1, x2, x3, t);
            final double next = Math.abs(dx) > 1e-12 ? t - err / dx : 0.5 * (lo + hi);
            t = (next > lo && next < hi) ? next : 0.5 * (lo + hi);
        }
        for (int iter = 0; iter < 40; iter++) {
            final double mid = 0.5 * (lo + hi);
            final double x = cubicBezier1D(x0, x1, x2, x3, mid);
            if (Math.abs(x - targetX) <= 1e-9) {
                t = mid;
                break;
            }
            if (x < targetX) {
                lo = mid;
            } else {
                hi = mid;
            }
            t = mid;
        }
        return cubicBezier1D(y0, y1, y2, y3, t);
    }

    private static double cubicBezier1D(
            final double p0, final double p1, final double p2, final double p3, final double t) {
        final double u = 1.0 - t;
        return u * u * u * p0 + 3.0 * u * u * t * p1 + 3.0 * u * t * t * p2 + t * t * t * p3;
    }

    private static double cubicBezierDerivative1D(
            final double p0, final double p1, final double p2, final double p3, final double t) {
        final double u = 1.0 - t;
        return 3.0 * u * u * (p1 - p0) + 6.0 * u * t * (p2 - p1) + 3.0 * t * t * (p3 - p2);
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double frameToTime(final double frame, final int startFrame, final double fps) {
        return (frame - startFrame) / fps;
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
