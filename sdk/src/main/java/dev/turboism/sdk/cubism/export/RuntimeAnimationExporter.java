package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private static final Set<String> EXP3_BLENDS = Set.of("Add", "Multiply", "Overwrite");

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
                        case POSE3 -> exportPose3Json(settings);
                        case FADE -> exportFadeJson(scene, settings);
                        case USERDATA3 -> exportUserData3Json(scene, settings);
                    };
            validate(kind, json);
            assets.add(new RuntimeAnimationAsset(settings.baseName() + kind.suffix(), kind, json));
        }
        return List.copyOf(assets);
    }

    /** Serializes {@code scene} as a validated Cubism Motion3 ({@code .motion3.json}) document. */
    public static String exportMotion3Json(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final double fps = scene.framesPerSecond();
        if (!Double.isFinite(fps) || fps <= 0.0) {
            throw new IllegalArgumentException("scene framesPerSecond must be finite and positive");
        }
        final int startFrame = scene.startFrame();
        final double duration = Math.max(0.0, scene.durationFrames() / fps);
        final List<AnimationAttribute> attributes = collectAttributes(scene.tracks());
        final List<Map<String, Object>> curves = new ArrayList<>();
        int totalSegments = 0;
        int totalPoints = 0;
        for (AnimationAttribute attribute : attributes) {
            if (attribute.kind() != AnimationAttributeKind.FLOAT
                    && attribute.kind() != AnimationAttributeKind.INTEGER) {
                continue;
            }
            final List<AnimationKeyframe> keys = attribute.keyframes().stream()
                    .filter(key -> key.value().isPresent())
                    .sorted(Comparator.comparingInt(AnimationKeyframe::frame))
                    .toList();
            if (keys.isEmpty()) {
                continue;
            }
            final List<Object> segments = new ArrayList<>();
            final AnimationKeyframe first = keys.get(0);
            segments.add(frameToTime(first.frame(), startFrame, fps));
            segments.add(first.value().orElseThrow());
            totalPoints++;
            for (int i = 0; i < keys.size() - 1; i++) {
                final AnimationKeyframe current = keys.get(i);
                final AnimationKeyframe next = keys.get(i + 1);
                final double t0 = frameToTime(current.frame(), startFrame, fps);
                final double v0 = current.value().orElseThrow();
                final double t1 = frameToTime(next.frame(), startFrame, fps);
                final double v1 = next.value().orElseThrow();
                final AnimationCurveType curveType = current.curveType().orElse(scene.defaultCurveType());
                switch (curveType) {
                    case BEZIER, SMOOTH -> {
                        final AnimationBezierHandle out = current.outHandle().orElse(null);
                        final AnimationBezierHandle in = next.inHandle().orElse(null);
                        final double c1t =
                                out != null ? frameToTime(out.frame(), startFrame, fps) : t0 + (t1 - t0) / 3.0;
                        final double c1v = out != null ? out.value() : v0 + (v1 - v0) / 3.0;
                        final double c2t =
                                in != null ? frameToTime(in.frame(), startFrame, fps) : t0 + 2.0 * (t1 - t0) / 3.0;
                        final double c2v = in != null ? in.value() : v0 + 2.0 * (v1 - v0) / 3.0;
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
            } else if (attribute.effectId().toLowerCase(java.util.Locale.ROOT).contains("opacity")
                    || attribute.id().startsWith("Part")) {
                target = "PartOpacity";
                id = attribute.id();
            } else {
                target = "Model";
                id = attribute.id();
            }
            final Map<String, Object> curve = new LinkedHashMap<>();
            curve.put("Target", target);
            curve.put("Id", id);
            curve.put("Segments", segments);
            curves.add(curve);
        }

        final List<Map<String, Object>> userData = new ArrayList<>();
        int totalUserDataSize = 0;
        final List<Map.Entry<Integer, String>> sortedMarkers = scene.markers().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .toList();
        for (Map.Entry<Integer, String> entry : sortedMarkers) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("Time", frameToTime(entry.getKey(), startFrame, fps));
            item.put("Value", entry.getValue());
            userData.add(item);
            totalUserDataSize += entry.getValue().length();
        }

        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("Duration", duration);
        meta.put("Fps", fps);
        meta.put("Loop", scene.loopMotion());
        meta.put("AreBeziersRestricted", true);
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
        final String json = Json.stringify(root);
        validate(RuntimeAnimationAssetKind.MOTION3, json);
        return json;
    }

    /** Serializes a validated Cubism Expression3 ({@code .exp3.json}) document. */
    public static String exportExp3Json(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final List<Map<String, Object>> parameters = new ArrayList<>();
        if (!settings.expressionParameters().isEmpty()) {
            for (RuntimeAnimationExportSettings.ExpressionParameter param : settings.expressionParameters()) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", param.id());
                item.put("Value", param.value());
                item.put("Blend", param.blend());
                parameters.add(item);
            }
        } else {
            final int sampleFrame = scene.playheadFrame();
            final Set<String> seen = new LinkedHashSet<>();
            for (AnimationAttribute attribute : collectAttributes(scene.tracks())) {
                if (attribute.parameterId().isEmpty()) {
                    continue;
                }
                final String paramId = attribute.parameterId().orElseThrow().value();
                if (!seen.add(paramId)) {
                    continue;
                }
                final List<AnimationKeyframe> keys = attribute.keyframes().stream()
                        .filter(key -> key.value().isPresent())
                        .sorted(Comparator.comparingInt(AnimationKeyframe::frame))
                        .toList();
                if (keys.isEmpty()) {
                    continue;
                }
                double value = keys.get(0).value().orElseThrow();
                for (AnimationKeyframe key : keys) {
                    if (key.frame() <= sampleFrame) {
                        value = key.value().orElseThrow();
                    } else {
                        break;
                    }
                }
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", paramId);
                item.put("Value", value);
                item.put("Blend", "Add");
                parameters.add(item);
            }
        }

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Type", "Live2D Expression");
        root.put("FadeInTime", settings.fadeInTime());
        root.put("FadeOutTime", settings.fadeOutTime());
        root.put("Parameters", parameters);
        final String json = Json.stringify(root);
        validate(RuntimeAnimationAssetKind.EXP3, json);
        return json;
    }

    /** Serializes a validated Cubism Pose3 ({@code .pose3.json}) document. */
    public static String exportPose3Json(final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final List<List<Map<String, Object>>> groups = new ArrayList<>();
        for (List<RuntimeAnimationExportSettings.PosePart> group : settings.poseGroups()) {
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
        final String json = Json.stringify(root);
        validate(RuntimeAnimationAssetKind.POSE3, json);
        return json;
    }

    /** Serializes a validated Cubism Motion Fade ({@code .fade.json}) document. */
    public static String exportFadeJson(final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
        final Set<String> parameterIds = new LinkedHashSet<>();
        for (AnimationAttribute attribute : collectAttributes(scene.tracks())) {
            attribute.parameterId().ifPresent(id -> parameterIds.add(id.value()));
        }
        final List<String> ids = List.copyOf(parameterIds);
        final List<Double> fadeIns = new ArrayList<>(ids.size());
        final List<Double> fadeOuts = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            fadeIns.add(settings.fadeInTime());
            fadeOuts.add(settings.fadeOutTime());
        }
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Version", 0);
        root.put("FadeInTime", settings.fadeInTime());
        root.put("FadeOutTime", settings.fadeOutTime());
        root.put("ParameterIds", ids);
        root.put("ParameterFadeInTimes", fadeIns);
        root.put("ParameterFadeOutTimes", fadeOuts);
        final String json = Json.stringify(root);
        validate(RuntimeAnimationAssetKind.FADE, json);
        return json;
    }

    /** Serializes a validated Cubism UserData3 ({@code .userdata3.json}) document. */
    public static String exportUserData3Json(
            final AnimationScene scene, final RuntimeAnimationExportSettings settings) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(settings, "settings");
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
        } else {
            final List<Map.Entry<Integer, String>> sortedMarkers = scene.markers().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .toList();
            for (Map.Entry<Integer, String> marker : sortedMarkers) {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("Target", "SceneMarker");
                item.put("Id", "frame:" + marker.getKey());
                item.put("Value", marker.getValue());
                entries.add(item);
                totalSize += marker.getValue().length();
            }
        }
        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("UserDataCount", entries.size());
        meta.put("TotalUserDataSize", totalSize);

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("Version", 3);
        root.put("Meta", meta);
        root.put("UserData", entries);
        final String json = Json.stringify(root);
        validate(RuntimeAnimationAssetKind.USERDATA3, json);
        return json;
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
        switch (kind) {
            case MOTION3 -> validateMotion3(root);
            case EXP3 -> validateExp3(root);
            case POSE3 -> validatePose3(root);
            case FADE -> validateFade(root);
            case USERDATA3 -> validateUserData3(root);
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

    private static List<AnimationAttribute> collectAttributes(final List<AnimationTrack> tracks) {
        final List<AnimationAttribute> out = new ArrayList<>();
        for (AnimationTrack track : tracks) {
            collectTrackAttributes(track, out);
        }
        return out;
    }

    private static void collectTrackAttributes(final AnimationTrack track, final List<AnimationAttribute> out) {
        out.addAll(track.attributes());
        for (AnimationTrack child : track.children()) {
            collectTrackAttributes(child, out);
        }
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
