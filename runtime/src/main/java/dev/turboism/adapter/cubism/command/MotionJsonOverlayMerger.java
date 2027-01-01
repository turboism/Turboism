package dev.turboism.adapter.cubism.command;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure, event-driven lossless curve merger for Cubism 3 {@code .motion3.json} documents used when
 * {@code IMPORT_MOTION} runs with {@code overwriteExistingKeyframes = false}.
 *
 * <p>All parsing, merging, and serialization run strictly on the calling worker thread with zero
 * EDT dispatch, timers, or polling. Uninvolved parameter/part curves from the target track are
 * preserved verbatim; for shared {@code (Target, Id)} curves, non-overlapping keyframes and segment
 * types ({@code Linear}, {@code Bezier}, {@code Stepped}, {@code InverseStepped}) are preserved
 * while incoming keyframes take precedence on timestamp collisions.</p>
 */
final class MotionJsonOverlayMerger {

    static final int SEGMENT_LINEAR = 0;
    static final int SEGMENT_BEZIER = 1;
    static final int SEGMENT_STEPPED = 2;
    static final int SEGMENT_INVERSE_STEPPED = 3;

    static final double TIMESTAMP_EPSILON = 1e-6d;
    private static final double DEFAULT_FPS = 30.0d;
    private static final ObjectMapper MAPPER = RuntimeJson.standard();

    private MotionJsonOverlayMerger() {}

    /**
     * Reports whether an exported target-track {@code .motion3.json} snapshot contains any curves,
     * user-data events, or configured non-negative scene fade times ({@code Meta.FadeInTime} /
     * {@code Meta.FadeOutTime}) that require overlay merging.
     *
     * @param existingJson exported target-track JSON snapshot, may be {@code null} or blank
     * @return {@code true} when at least one non-empty curve, user-data entry, or non-negative
     *     scene fade time is present
     */
    static boolean hasExistingContent(final String existingJson) {
        final ObjectNode root = parseExistingRootIfValid(existingJson);
        return root != null && hasExistingContent(root);
    }

    /**
     * Parses {@code existingJson} at most once and merges it with {@code incomingJson} only when
     * the existing target-track snapshot contains at least one non-empty curve, user-data entry,
     * or configured non-negative scene fade time ({@code Meta.FadeInTime} / {@code Meta.FadeOutTime}).
     *
     * @param existingJson exported target-track JSON snapshot, may be {@code null}, blank, or malformed
     * @param incomingJson incoming {@code .motion3.json} (original file or normalized {@code .mtn})
     * @return merged {@code .motion3.json} document when existing content is present, otherwise empty
     * @throws IllegalArgumentException when existing content is present and either document contains
     *     invalid segments or {@code incomingJson} is malformed
     */
    static Optional<String> mergeIfExistingContent(final String existingJson, final String incomingJson) {
        Objects.requireNonNull(incomingJson, "incomingJson");
        final ObjectNode existingRoot = parseExistingRootIfValid(existingJson);
        if (existingRoot == null || !hasExistingContent(existingRoot)) {
            return Optional.empty();
        }
        return Optional.of(merge(existingRoot, incomingJson));
    }

    /**
     * Merges an existing target-track {@code .motion3.json} snapshot with an incoming
     * {@code .motion3.json} document without discarding uninvolved curves or non-overlapping
     * keyframes.
     *
     * @param existingJson exported {@code .motion3.json} representing the target track's current state
     * @param incomingJson incoming {@code .motion3.json} (original file or normalized {@code .mtn})
     * @return merged {@code .motion3.json} document ready for atomic host import
     * @throws IllegalArgumentException when either input is malformed or contains invalid segments
     */
    static String merge(final String existingJson, final String incomingJson) {
        Objects.requireNonNull(existingJson, "existingJson");
        Objects.requireNonNull(incomingJson, "incomingJson");

        final ObjectNode existingRoot = parseObjectRoot(existingJson, "existing");
        return merge(existingRoot, incomingJson);
    }

    private static ObjectNode parseExistingRootIfValid(final String existingJson) {
        if (existingJson == null || existingJson.isBlank()) {
            return null;
        }
        final JsonNode root;
        try {
            root = MAPPER.readTree(existingJson);
        } catch (JsonProcessingException ignored) {
            return null;
        }
        return root instanceof ObjectNode objectNode ? objectNode : null;
    }

    private static boolean hasExistingContent(final ObjectNode root) {
        final JsonNode curves = root.get("Curves");
        if (curves != null && curves.isArray()) {
            for (JsonNode curve : curves) {
                if (curve != null && curve.isObject()) {
                    final JsonNode segments = curve.get("Segments");
                    if (segments != null && segments.isArray() && segments.size() >= 2) {
                        return true;
                    }
                }
            }
        }
        final JsonNode userData = root.get("UserData");
        if (userData != null && userData.isArray() && !userData.isEmpty()) {
            return true;
        }
        return hasExistingMetaFadeTime(root.get("Meta"));
    }

    private static boolean hasExistingMetaFadeTime(final JsonNode meta) {
        return readOptionalNonNegativeDouble(meta, "FadeInTime") != null
                || readOptionalNonNegativeDouble(meta, "FadeOutTime") != null;
    }

    private static String merge(final ObjectNode existingRoot, final String incomingJson) {
        final ObjectNode incomingRoot = parseObjectRoot(incomingJson, "incoming");

        final Map<CurveKey, ParsedCurve> existingCurves = parseCurves(existingRoot, false);
        final Map<CurveKey, ParsedCurve> incomingCurves = parseCurves(incomingRoot, true);

        final List<MergedCurve> mergedCurves = new ArrayList<>(existingCurves.size() + incomingCurves.size());
        for (Map.Entry<CurveKey, ParsedCurve> entry : existingCurves.entrySet()) {
            final ParsedCurve incoming = incomingCurves.get(entry.getKey());
            if (incoming == null) {
                mergedCurves.add(toMergedCurve(entry.getValue()));
            } else {
                mergedCurves.add(mergeCurvePair(entry.getValue(), incoming));
            }
        }
        for (Map.Entry<CurveKey, ParsedCurve> entry : incomingCurves.entrySet()) {
            if (!existingCurves.containsKey(entry.getKey())) {
                mergedCurves.add(toMergedCurve(entry.getValue()));
            }
        }

        final List<UserDataEntry> mergedUserData =
                mergeUserData(parseUserData(existingRoot), parseUserData(incomingRoot));

        final ObjectNode outRoot = MAPPER.createObjectNode();
        final JsonNode incomingVersion = incomingRoot.get("Version");
        if (incomingVersion != null && incomingVersion.isIntegralNumber()) {
            outRoot.put("Version", incomingVersion.asInt());
        } else {
            outRoot.put("Version", VerifiedEditorFileCommandOperations.SUPPORTED_MOTION3_VERSION);
        }

        int totalSegments = 0;
        int totalPoints = 0;
        double maxTime = 0.0d;
        final ArrayNode outCurves = MAPPER.createArrayNode();
        for (MergedCurve curve : mergedCurves) {
            if (curve.segmentArray().size() < 2) {
                continue;
            }
            totalSegments += curve.segmentCount();
            totalPoints += curve.pointCount();
            if (curve.maxTime() > maxTime) {
                maxTime = curve.maxTime();
            }
            final ObjectNode curveNode = MAPPER.createObjectNode();
            curveNode.put("Target", curve.target());
            curveNode.put("Id", curve.id());
            if (curve.fadeInTime() != null) {
                curveNode.put("FadeInTime", curve.fadeInTime());
            }
            if (curve.fadeOutTime() != null) {
                curveNode.put("FadeOutTime", curve.fadeOutTime());
            }
            curveNode.set("Segments", curve.segmentArray());
            outCurves.add(curveNode);
        }

        int totalUserDataSize = 0;
        final ArrayNode outUserData = MAPPER.createArrayNode();
        for (UserDataEntry entry : mergedUserData) {
            if (entry.time() > maxTime) {
                maxTime = entry.time();
            }
            totalUserDataSize += entry.value().getBytes(StandardCharsets.UTF_8).length;
            final ObjectNode udNode = MAPPER.createObjectNode();
            udNode.put("Time", entry.time());
            udNode.put("Value", entry.value());
            outUserData.add(udNode);
        }

        final JsonNode existingMeta = existingRoot.get("Meta");
        final JsonNode incomingMeta = incomingRoot.get("Meta");
        final double duration = Math.max(
                maxTime,
                Math.max(
                        readNonNegativeDouble(existingMeta, "Duration", 0.0d),
                        readNonNegativeDouble(incomingMeta, "Duration", 0.0d)));
        final double fps =
                readPositiveDouble(incomingMeta, "Fps", readPositiveDouble(existingMeta, "Fps", DEFAULT_FPS));
        final boolean loop = readBoolean(incomingMeta, "Loop", readBoolean(existingMeta, "Loop", false));
        final boolean areBeziersRestricted = readBoolean(
                incomingMeta, "AreBeziersRestricted", readBoolean(existingMeta, "AreBeziersRestricted", true));
        final Double fadeInTime = resolveMetaFadeTime(incomingMeta, existingMeta, "FadeInTime");
        final Double fadeOutTime = resolveMetaFadeTime(incomingMeta, existingMeta, "FadeOutTime");

        final ObjectNode outMeta = MAPPER.createObjectNode();
        outMeta.put("Duration", duration);
        outMeta.put("Fps", fps);
        outMeta.put("Loop", loop);
        outMeta.put("AreBeziersRestricted", areBeziersRestricted);
        outMeta.put("CurveCount", outCurves.size());
        outMeta.put("TotalSegmentCount", totalSegments);
        outMeta.put("TotalPointCount", totalPoints);
        outMeta.put("UserDataCount", outUserData.size());
        outMeta.put("TotalUserDataSize", totalUserDataSize);
        if (fadeInTime != null) {
            outMeta.put("FadeInTime", fadeInTime);
        }
        if (fadeOutTime != null) {
            outMeta.put("FadeOutTime", fadeOutTime);
        }

        outRoot.set("Meta", outMeta);
        outRoot.set("Curves", outCurves);
        if (!outUserData.isEmpty()) {
            outRoot.set("UserData", outUserData);
        }

        try {
            return MAPPER.writeValueAsString(outRoot);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Failed to serialize merged motion3.json", failure);
        }
    }

    /**
     * Reports whether the UTF-8 byte length of {@code text} exceeds {@code limit} without
     * allocating a full encoded {@code byte[]}.
     */
    static boolean utf8LengthExceeds(final String text, final long limit) {
        long bytes = 0L;
        final int length = text.length();
        for (int i = 0; i < length; i++) {
            final char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1L;
            } else if (c < 0x800) {
                bytes += 2L;
            } else if (Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4L;
                i++;
            } else if (Character.isSurrogate(c)) {
                bytes += 1L;
            } else {
                bytes += 3L;
            }
            if (bytes > limit) {
                return true;
            }
        }
        return false;
    }

    private static ObjectNode parseObjectRoot(final String json, final String label) {
        final JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Malformed " + label + " motion3.json", failure);
        }
        if (!(root instanceof ObjectNode objectNode)) {
            throw new IllegalArgumentException("Expected JSON object for " + label + " motion3.json");
        }
        return objectNode;
    }

    private static Map<CurveKey, ParsedCurve> parseCurves(final ObjectNode root, final boolean fromIncoming) {
        final Map<CurveKey, ParsedCurve> result = new LinkedHashMap<>();
        final JsonNode curvesNode = root.get("Curves");
        if (curvesNode == null || !curvesNode.isArray()) {
            return result;
        }
        for (JsonNode curveNode : curvesNode) {
            if (curveNode == null || !curveNode.isObject()) {
                continue;
            }
            final JsonNode targetNode = curveNode.get("Target");
            final JsonNode idNode = curveNode.get("Id");
            if (targetNode == null || !targetNode.isTextual() || idNode == null || !idNode.isTextual()) {
                continue;
            }
            final String target = targetNode.asText();
            final String id = idNode.asText();
            final Double fadeIn = readOptionalFiniteDouble(curveNode, "FadeInTime");
            final Double fadeOut = readOptionalFiniteDouble(curveNode, "FadeOutTime");
            final JsonNode segmentsNode = curveNode.get("Segments");
            if (segmentsNode == null || !segmentsNode.isArray() || segmentsNode.size() < 2) {
                continue;
            }
            final List<Keyframe> keyframes = parseSegments(segmentsNode, fromIncoming);
            if (!keyframes.isEmpty()) {
                result.put(new CurveKey(target, id), new ParsedCurve(target, id, fadeIn, fadeOut, keyframes));
            }
        }
        return result;
    }

    private static List<Keyframe> parseSegments(final JsonNode segmentsNode, final boolean fromIncoming) {
        final int size = segmentsNode.size();
        if (size < 2) {
            return List.of();
        }
        final List<Keyframe> keyframes = new ArrayList<>();
        final double t0 = requireFiniteDouble(segmentsNode.get(0), "initial time");
        final double v0 = requireFiniteDouble(segmentsNode.get(1), "initial value");
        keyframes.add(new Keyframe(t0, v0, null, fromIncoming, 0));

        int cursor = 2;
        int index = 1;
        while (cursor < size) {
            final JsonNode typeNode = segmentsNode.get(cursor);
            if (typeNode == null || !typeNode.isNumber()) {
                throw new IllegalArgumentException("Expected numeric segment type at index " + cursor);
            }
            final int type = typeNode.asInt();
            switch (type) {
                case SEGMENT_LINEAR, SEGMENT_STEPPED, SEGMENT_INVERSE_STEPPED -> {
                    if (cursor + 2 >= size) {
                        throw new IllegalArgumentException("Truncated motion3.json segment at index " + cursor);
                    }
                    final double t = requireFiniteDouble(segmentsNode.get(cursor + 1), "segment time");
                    final double v = requireFiniteDouble(segmentsNode.get(cursor + 2), "segment value");
                    keyframes.add(
                            new Keyframe(t, v, new SegmentSpec(type, 0.0d, 0.0d, 0.0d, 0.0d), fromIncoming, index));
                    cursor += 3;
                }
                case SEGMENT_BEZIER -> {
                    if (cursor + 6 >= size) {
                        throw new IllegalArgumentException("Truncated motion3.json Bezier segment at index " + cursor);
                    }
                    final double cx1 = requireFiniteDouble(segmentsNode.get(cursor + 1), "bezier cx1");
                    final double cy1 = requireFiniteDouble(segmentsNode.get(cursor + 2), "bezier cy1");
                    final double cx2 = requireFiniteDouble(segmentsNode.get(cursor + 3), "bezier cx2");
                    final double cy2 = requireFiniteDouble(segmentsNode.get(cursor + 4), "bezier cy2");
                    final double t = requireFiniteDouble(segmentsNode.get(cursor + 5), "bezier time");
                    final double v = requireFiniteDouble(segmentsNode.get(cursor + 6), "bezier value");
                    keyframes.add(new Keyframe(t, v, SegmentSpec.bezier(cx1, cy1, cx2, cy2), fromIncoming, index));
                    cursor += 7;
                }
                default -> throw new IllegalArgumentException("Unsupported motion3.json segment type: " + type);
            }
            index++;
        }
        return keyframes;
    }

    private static MergedCurve toMergedCurve(final ParsedCurve curve) {
        return serializeCurve(curve.target(), curve.id(), curve.fadeInTime(), curve.fadeOutTime(), curve.keyframes());
    }

    private static MergedCurve mergeCurvePair(final ParsedCurve existing, final ParsedCurve incoming) {
        final List<Keyframe> combined = new ArrayList<>(
                existing.keyframes().size() + incoming.keyframes().size());
        combined.addAll(incoming.keyframes());
        final double[] incomingTimes = sortedKeyframeTimestamps(incoming.keyframes());
        for (Keyframe existingKey : existing.keyframes()) {
            if (!hasTimestampCollision(incomingTimes, existingKey.time())) {
                combined.add(existingKey);
            }
        }
        combined.sort(Comparator.comparingDouble(Keyframe::time).thenComparing(Keyframe::fromIncoming));

        final Double fadeIn = incoming.fadeInTime() != null ? incoming.fadeInTime() : existing.fadeInTime();
        final Double fadeOut = incoming.fadeOutTime() != null ? incoming.fadeOutTime() : existing.fadeOutTime();
        return serializeCurve(existing.target(), existing.id(), fadeIn, fadeOut, combined);
    }

    private static double[] sortedKeyframeTimestamps(final List<Keyframe> keyframes) {
        final int size = keyframes.size();
        final double[] times = new double[size];
        boolean sorted = true;
        double prev = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < size; i++) {
            final double time = keyframes.get(i).time();
            times[i] = time;
            if (i > 0 && Double.compare(time, prev) < 0) {
                sorted = false;
            }
            prev = time;
        }
        if (!sorted) {
            Arrays.sort(times);
        }
        return times;
    }

    private static double[] sortedUserDataTimestamps(final List<UserDataEntry> entries) {
        final int size = entries.size();
        final double[] times = new double[size];
        boolean sorted = true;
        double prev = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < size; i++) {
            final double time = entries.get(i).time();
            times[i] = time;
            if (i > 0 && Double.compare(time, prev) < 0) {
                sorted = false;
            }
            prev = time;
        }
        if (!sorted) {
            Arrays.sort(times);
        }
        return times;
    }

    private static boolean hasTimestampCollision(final double[] sortedTimes, final double time) {
        if (sortedTimes.length == 0) {
            return false;
        }
        final int idx = Arrays.binarySearch(sortedTimes, time);
        if (idx >= 0) {
            return true;
        }
        final int insertionPoint = -(idx + 1);
        if (insertionPoint > 0 && Math.abs(sortedTimes[insertionPoint - 1] - time) <= TIMESTAMP_EPSILON) {
            return true;
        }
        return insertionPoint < sortedTimes.length && Math.abs(sortedTimes[insertionPoint] - time) <= TIMESTAMP_EPSILON;
    }

    private static MergedCurve serializeCurve(
            final String target,
            final String id,
            final Double fadeInTime,
            final Double fadeOutTime,
            final List<Keyframe> keyframes) {
        final ArrayNode segments = MAPPER.createArrayNode();
        if (keyframes.isEmpty()) {
            return new MergedCurve(target, id, fadeInTime, fadeOutTime, segments, 0, 0, 0.0d);
        }
        final Keyframe first = keyframes.get(0);
        segments.add(first.time());
        segments.add(first.value());

        int segmentCount = 0;
        int pointCount = 1;
        double maxTime = Math.max(0.0d, first.time());

        for (int i = 1; i < keyframes.size(); i++) {
            final Keyframe prev = keyframes.get(i - 1);
            final Keyframe curr = keyframes.get(i);
            if (curr.time() > maxTime) {
                maxTime = curr.time();
            }
            final SegmentSpec spec = resolveSegmentSpec(prev, curr);
            segments.add(spec.type());
            if (spec.type() == SEGMENT_BEZIER) {
                segments.add(spec.cx1());
                segments.add(spec.cy1());
                segments.add(spec.cx2());
                segments.add(spec.cy2());
                segments.add(curr.time());
                segments.add(curr.value());
                pointCount += 3;
            } else {
                segments.add(curr.time());
                segments.add(curr.value());
                pointCount += 1;
            }
            segmentCount++;
        }
        return new MergedCurve(target, id, fadeInTime, fadeOutTime, segments, segmentCount, pointCount, maxTime);
    }

    private static SegmentSpec resolveSegmentSpec(final Keyframe prev, final Keyframe curr) {
        final SegmentSpec incomingSpec = curr.incomingSegment();
        if (incomingSpec == null) {
            return SegmentSpec.linear();
        }
        if (prev.fromIncoming() == curr.fromIncoming() && curr.sourceIndex() == prev.sourceIndex() + 1) {
            return incomingSpec;
        }
        if (incomingSpec.type() != SEGMENT_BEZIER) {
            return incomingSpec;
        }
        return SegmentSpec.linear();
    }

    private static List<UserDataEntry> parseUserData(final ObjectNode root) {
        final JsonNode userDataNode = root.get("UserData");
        if (userDataNode == null || !userDataNode.isArray()) {
            return List.of();
        }
        final List<UserDataEntry> entries = new ArrayList<>();
        for (JsonNode node : userDataNode) {
            if (node == null || !node.isObject()) {
                continue;
            }
            final JsonNode timeNode = node.get("Time");
            final JsonNode valueNode = node.get("Value");
            if (timeNode != null && timeNode.isNumber() && valueNode != null && valueNode.isTextual()) {
                final double time = timeNode.asDouble();
                if (Double.isFinite(time)) {
                    entries.add(new UserDataEntry(time, valueNode.asText()));
                }
            }
        }
        return entries;
    }

    private static List<UserDataEntry> mergeUserData(
            final List<UserDataEntry> existing, final List<UserDataEntry> incoming) {
        if (existing.isEmpty()) {
            return incoming;
        }
        if (incoming.isEmpty()) {
            return existing;
        }
        final List<UserDataEntry> merged = new ArrayList<>(existing.size() + incoming.size());
        merged.addAll(incoming);
        final double[] incomingTimes = sortedUserDataTimestamps(incoming);
        for (UserDataEntry entry : existing) {
            if (!hasTimestampCollision(incomingTimes, entry.time())) {
                merged.add(entry);
            }
        }
        merged.sort(Comparator.comparingDouble(UserDataEntry::time));
        return merged;
    }

    private static double requireFiniteDouble(final JsonNode node, final String label) {
        if (node == null || !node.isNumber()) {
            throw new IllegalArgumentException("Expected finite number for " + label);
        }
        final double value = node.asDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite number for " + label);
        }
        return value;
    }

    private static Double readOptionalFiniteDouble(final JsonNode object, final String field) {
        final JsonNode node = object.get(field);
        if (node == null || !node.isNumber()) {
            return null;
        }
        final double value = node.asDouble();
        return Double.isFinite(value) ? value : null;
    }

    private static Double resolveMetaFadeTime(
            final JsonNode incomingMeta, final JsonNode existingMeta, final String field) {
        final Double incoming = readOptionalNonNegativeDouble(incomingMeta, field);
        return incoming != null ? incoming : readOptionalNonNegativeDouble(existingMeta, field);
    }

    private static Double readOptionalNonNegativeDouble(final JsonNode meta, final String field) {
        if (meta == null || !meta.isObject()) {
            return null;
        }
        final JsonNode node = meta.get(field);
        if (node != null && node.isNumber()) {
            final double value = node.asDouble();
            if (Double.isFinite(value) && value >= 0.0d) {
                return value == 0.0d ? 0.0d : value;
            }
        }
        return null;
    }

    private static double readNonNegativeDouble(final JsonNode meta, final String field, final double fallback) {
        if (meta == null || !meta.isObject()) {
            return fallback;
        }
        final JsonNode node = meta.get(field);
        if (node != null && node.isNumber()) {
            final double value = node.asDouble();
            if (Double.isFinite(value) && value >= 0.0d) {
                return value;
            }
        }
        return fallback;
    }

    private static double readPositiveDouble(final JsonNode meta, final String field, final double fallback) {
        if (meta == null || !meta.isObject()) {
            return fallback;
        }
        final JsonNode node = meta.get(field);
        if (node != null && node.isNumber()) {
            final double value = node.asDouble();
            if (Double.isFinite(value) && value > 0.0d) {
                return value;
            }
        }
        return fallback;
    }

    private static boolean readBoolean(final JsonNode meta, final String field, final boolean fallback) {
        if (meta == null || !meta.isObject()) {
            return fallback;
        }
        final JsonNode node = meta.get(field);
        return node != null && node.isBoolean() ? node.asBoolean() : fallback;
    }

    private record CurveKey(String target, String id) {}

    private record SegmentSpec(int type, double cx1, double cy1, double cx2, double cy2) {
        static SegmentSpec linear() {
            return new SegmentSpec(SEGMENT_LINEAR, 0.0d, 0.0d, 0.0d, 0.0d);
        }

        static SegmentSpec bezier(final double cx1, final double cy1, final double cx2, final double cy2) {
            return new SegmentSpec(SEGMENT_BEZIER, cx1, cy1, cx2, cy2);
        }
    }

    private record Keyframe(
            double time, double value, SegmentSpec incomingSegment, boolean fromIncoming, int sourceIndex) {}

    private record ParsedCurve(
            String target, String id, Double fadeInTime, Double fadeOutTime, List<Keyframe> keyframes) {}

    private record MergedCurve(
            String target,
            String id,
            Double fadeInTime,
            Double fadeOutTime,
            ArrayNode segmentArray,
            int segmentCount,
            int pointCount,
            double maxTime) {}

    private record UserDataEntry(double time, String value) {}
}
