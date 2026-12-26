package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-SDK normalizer that parses legacy Cubism 2.x {@code .mtn} motion text and converts it into a
 * standard Cubism 3 {@code .motion3.json} payload without touching Swing dialogs or legacy host
 * track types.
 */
@CubismEditor
public final class MtnMotionNormalizer {

    /** Maximum permitted UTF-8 byte length of a legacy {@code .mtn} input payload (16 MiB). */
    public static final int MAX_MTN_BYTES = 16 * 1024 * 1024;

    /** Default frame rate used when an {@code .mtn} file omits {@code $fps}. */
    public static final double DEFAULT_FPS = 30.0d;

    /** Default fade duration in seconds when {@code $fadein} or {@code $fadeout} is omitted. */
    public static final double DEFAULT_FADE_SECONDS = 1.0d;

    private static final String VISIBLE_PREFIX = "VISIBLE:";
    private static final String PARTS_PREFIX = "PARTS_";
    private static final String FADE_IN_PREFIX = "$fadein:";
    private static final String FADE_OUT_PREFIX = "$fadeout:";

    private MtnMotionNormalizer() {}

    /**
     * Validates that a legacy {@code .mtn} simplification threshold is finite and non-negative.
     *
     * @param simplificationThreshold value tolerance ({@code 0.0} keeps every sample)
     * @return the validated threshold
     * @throws IllegalArgumentException when the threshold is non-finite or negative
     */
    public static double validateSimplificationThreshold(final double simplificationThreshold) {
        if (!Double.isFinite(simplificationThreshold) || simplificationThreshold < 0.0d) {
            throw new IllegalArgumentException("simplificationThreshold must be finite and >= 0");
        }
        return simplificationThreshold;
    }

    /**
     * Parses legacy {@code .mtn} text and produces a normalized Cubism 3 {@code .motion3.json}
     * document using optional Ramer-Douglas-Peucker linear simplification.
     *
     * @param mtnText raw UTF-8 text of a {@code .mtn} motion file
     * @param simplificationThreshold finite non-negative value tolerance ({@code 0.0} keeps every sample)
     * @return normalized {@code .motion3.json} text and summary metadata
     * @throws NullPointerException when {@code mtnText} is {@code null}
     * @throws IllegalArgumentException when the input is blank, oversized, malformed, or contains no curves
     */
    public static NormalizedMotion normalize(final String mtnText, final double simplificationThreshold) {
        Objects.requireNonNull(mtnText, "mtnText");
        validateSimplificationThreshold(simplificationThreshold);
        if (mtnText.isEmpty() || mtnText.isBlank()) {
            throw new IllegalArgumentException("MTN content must not be blank");
        }
        if (utf8LengthExceeds(mtnText, MAX_MTN_BYTES)) {
            throw new IllegalArgumentException("MTN content exceeds maximum size of " + MAX_MTN_BYTES + " bytes");
        }

        double fps = DEFAULT_FPS;
        double globalFadeInSeconds = DEFAULT_FADE_SECONDS;
        double globalFadeOutSeconds = DEFAULT_FADE_SECONDS;
        final Map<String, Double> curveFadeInSeconds = new LinkedHashMap<>();
        final Map<String, Double> curveFadeOutSeconds = new LinkedHashMap<>();
        final List<RawCurve> rawCurves = new ArrayList<>();

        final int textLength = mtnText.length();
        int lineIdx = 0;
        int cursor = 0;
        while (true) {
            final int lineBreak = nextLineBreakIndex(mtnText, cursor, textLength);
            final int contentStart = trimStartIndex(mtnText, cursor, lineBreak);
            final int contentEnd = trimEndIndex(mtnText, contentStart, lineBreak);
            if (contentEnd > contentStart && mtnText.charAt(contentStart) != '#') {
                final String trimmed = mtnText.substring(contentStart, contentEnd);
                final int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    throw new IllegalArgumentException("Malformed MTN line " + (lineIdx + 1) + ": missing '='");
                }
                final String key = trimmed.substring(0, eq).trim();
                final String rawValue = trimmed.substring(eq + 1).trim();
                if (key.isEmpty()) {
                    throw new IllegalArgumentException("Malformed MTN line " + (lineIdx + 1) + ": empty key");
                }

                if (key.startsWith("$")) {
                    final String lowerKey = key.toLowerCase(Locale.ROOT);
                    if ("$fps".equals(lowerKey)) {
                        fps = parsePositiveFinite(rawValue, "$fps", lineIdx + 1);
                    } else if ("$fadein".equals(lowerKey)) {
                        globalFadeInSeconds = parseNonNegativeFinite(rawValue, "$fadein", lineIdx + 1) / 1000.0d;
                    } else if ("$fadeout".equals(lowerKey)) {
                        globalFadeOutSeconds = parseNonNegativeFinite(rawValue, "$fadeout", lineIdx + 1) / 1000.0d;
                    } else if (lowerKey.startsWith(FADE_IN_PREFIX)) {
                        final String targetId =
                                key.substring(FADE_IN_PREFIX.length()).trim();
                        if (!targetId.isEmpty()) {
                            curveFadeInSeconds.put(
                                    targetId, parseNonNegativeFinite(rawValue, key, lineIdx + 1) / 1000.0d);
                        }
                    } else if (lowerKey.startsWith(FADE_OUT_PREFIX)) {
                        final String targetId =
                                key.substring(FADE_OUT_PREFIX.length()).trim();
                        if (!targetId.isEmpty()) {
                            curveFadeOutSeconds.put(
                                    targetId, parseNonNegativeFinite(rawValue, key, lineIdx + 1) / 1000.0d);
                        }
                    }
                } else {
                    final String target;
                    final String id;
                    if (key.startsWith(VISIBLE_PREFIX)) {
                        target = "PartOpacity";
                        id = key.substring(VISIBLE_PREFIX.length()).trim();
                    } else if (key.startsWith(PARTS_PREFIX)) {
                        target = "PartOpacity";
                        id = key;
                    } else {
                        target = "Parameter";
                        id = key;
                    }
                    if (id.isEmpty()) {
                        throw new IllegalArgumentException("Malformed MTN line " + (lineIdx + 1) + ": empty curve id");
                    }

                    final double[] samples = parseSamples(rawValue, lineIdx + 1);
                    if (samples.length == 0) {
                        throw new IllegalArgumentException(
                                "Malformed MTN line " + (lineIdx + 1) + ": empty sample array");
                    }
                    rawCurves.add(new RawCurve(target, id, samples));
                }
            }
            if (lineBreak >= textLength) {
                break;
            }
            final boolean crlf = mtnText.charAt(lineBreak) == '\r'
                    && lineBreak + 1 < textLength
                    && mtnText.charAt(lineBreak + 1) == '\n';
            cursor = lineBreak + (crlf ? 2 : 1);
            lineIdx++;
        }

        if (rawCurves.isEmpty()) {
            throw new IllegalArgumentException("MTN content contains no parameter or part curves");
        }

        int maxSamples = 1;
        for (RawCurve curve : rawCurves) {
            if (curve.samples.length > maxSamples) {
                maxSamples = curve.samples.length;
            }
        }
        final double duration = maxSamples > 1 ? (maxSamples - 1) / fps : 0.0d;

        int totalSegments = 0;
        int totalPoints = 0;
        final List<SimplifiedCurve> simplifiedCurves = new ArrayList<>(rawCurves.size());
        for (RawCurve raw : rawCurves) {
            final List<SamplePoint> points = buildPoints(raw.samples, fps, duration, simplificationThreshold);
            final int segments = Math.max(0, points.size() - 1);
            totalSegments += segments;
            totalPoints += points.size();
            final Double fadeIn = curveFadeInSeconds.get(raw.id);
            final Double fadeOut = curveFadeOutSeconds.get(raw.id);
            simplifiedCurves.add(new SimplifiedCurve(raw.target, raw.id, fadeIn, fadeOut, points));
        }

        final String json = renderMotion3Json(
                fps, duration, globalFadeInSeconds, globalFadeOutSeconds, simplifiedCurves, totalSegments, totalPoints);
        return new NormalizedMotion(json, fps, duration, simplifiedCurves.size(), totalPoints);
    }

    /**
     * Reports whether the UTF-8 encoding of {@code text} exceeds {@code limit} without materializing
     * that encoding, matching {@link String#getBytes(java.nio.charset.Charset)} for UTF-8 exactly:
     * one byte for ASCII and for an unpaired surrogate (the encoder's {@code '?'} replacement), two
     * for U+0080..U+07FF, three for the BMP above that, and four for a surrogate pair.
     *
     * @param text input text to measure
     * @param limit inclusive byte bound
     * @return {@code true} once the encoded length is known to be greater than {@code limit}
     */
    private static boolean utf8LengthExceeds(final String text, final int limit) {
        int bytes = 0;
        final int length = text.length();
        for (int i = 0; i < length; i++) {
            final char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c)) {
                if (i + 1 < length && Character.isLowSurrogate(text.charAt(i + 1))) {
                    bytes += 4;
                    i++;
                } else {
                    bytes += 1;
                }
            } else if (Character.isLowSurrogate(c)) {
                bytes += 1;
            } else {
                bytes += 3;
            }
            if (bytes > limit) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the index of the first line-break character in {@code [from, to)}, mirroring the
     * {@code \R} metacharacter the former {@code split} call used: CR, LF, vertical tab, form feed,
     * NEL, LINE SEPARATOR, or PARAGRAPH SEPARATOR.
     *
     * @param text line-scanned text
     * @param from first index of the current line
     * @param to exclusive scan bound, usually {@code text.length()}
     * @return the line-break index, or {@code to} when the line runs to the bound
     */
    private static int nextLineBreakIndex(final String text, final int from, final int to) {
        for (int i = from; i < to; i++) {
            final char c = text.charAt(i);
            if (c == '\n'
                    || c == '\r'
                    || c == '\u000B'
                    || c == '\f'
                    || c == '\u0085'
                    || c == '\u2028'
                    || c == '\u2029') {
                return i;
            }
        }
        return to;
    }

    /**
     * Returns the first index in {@code [start, end)} that {@link String#trim()} would keep.
     *
     * @param text line-scanned text
     * @param start first index of the line
     * @param end exclusive end of the line
     * @return the first index of the trimmed line, or {@code end} when the line is blank
     */
    private static int trimStartIndex(final String text, final int start, final int end) {
        int i = start;
        while (i < end && text.charAt(i) <= ' ') {
            i++;
        }
        return i;
    }

    /**
     * Returns the exclusive end index in {@code [start, end)} that {@link String#trim()} would keep.
     *
     * @param text line-scanned text
     * @param start first kept index of the trimmed line
     * @param end exclusive end of the line
     * @return the exclusive end of the trimmed line, or {@code start} when the line is blank
     */
    private static int trimEndIndex(final String text, final int start, final int end) {
        int i = end;
        while (i > start && text.charAt(i - 1) <= ' ') {
            i--;
        }
        return i;
    }

    private static List<SamplePoint> buildPoints(
            final double[] samples, final double fps, final double duration, final double threshold) {
        if (samples.length == 1) {
            final List<SamplePoint> single = new ArrayList<>(2);
            single.add(new SamplePoint(0.0d, samples[0]));
            if (duration > 0.0d) {
                single.add(new SamplePoint(duration, samples[0]));
            }
            return single;
        }
        final List<SamplePoint> all = new ArrayList<>(samples.length);
        for (int i = 0; i < samples.length; i++) {
            all.add(new SamplePoint(i / fps, samples[i]));
        }
        if (threshold == 0.0d || all.size() <= 2) {
            return all;
        }
        final boolean[] keep = new boolean[all.size()];
        keep[0] = true;
        keep[all.size() - 1] = true;
        simplifyRange(all, 0, all.size() - 1, threshold, keep);
        final List<SamplePoint> reduced = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (keep[i]) {
                reduced.add(all.get(i));
            }
        }
        return reduced;
    }

    private static void simplifyRange(
            final List<SamplePoint> points,
            final int start,
            final int end,
            final double threshold,
            final boolean[] keep) {
        if (end - start <= 1) {
            return;
        }
        final SamplePoint first = points.get(start);
        final SamplePoint last = points.get(end);
        final double dt = last.time - first.time;
        double maxError = -1.0d;
        int splitIndex = -1;
        for (int i = start + 1; i < end; i++) {
            final SamplePoint current = points.get(i);
            final double ratio = dt > 0.0d ? (current.time - first.time) / dt : 0.0d;
            final double interpolated = first.value + (last.value - first.value) * ratio;
            final double error = Math.abs(current.value - interpolated);
            if (error > maxError) {
                maxError = error;
                splitIndex = i;
            }
        }
        if (splitIndex > start && maxError > threshold) {
            keep[splitIndex] = true;
            simplifyRange(points, start, splitIndex, threshold, keep);
            simplifyRange(points, splitIndex, end, threshold, keep);
        }
    }

    private static double[] parseSamples(final String rawValue, final int lineNumber) {
        if (rawValue.isEmpty()) {
            return new double[0];
        }
        final String[] tokens = rawValue.split(",");
        final double[] values = new double[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            final String token = tokens[i].trim();
            if (token.isEmpty()) {
                throw new IllegalArgumentException("Malformed MTN line " + lineNumber + ": empty sample at index " + i);
            }
            try {
                final double parsed = Double.parseDouble(token);
                if (!Double.isFinite(parsed)) {
                    throw new IllegalArgumentException(
                            "Malformed MTN line " + lineNumber + ": non-finite sample '" + token + "'");
                }
                values[i] = parsed;
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException(
                        "Malformed MTN line " + lineNumber + ": invalid number '" + token + "'", failure);
            }
        }
        return values;
    }

    private static double parsePositiveFinite(final String raw, final String key, final int lineNumber) {
        final double value = parseNonNegativeFinite(raw, key, lineNumber);
        if (value <= 0.0d) {
            throw new IllegalArgumentException("Malformed MTN line " + lineNumber + ": " + key + " must be > 0");
        }
        return value;
    }

    private static double parseNonNegativeFinite(final String raw, final String key, final int lineNumber) {
        try {
            final double value = Double.parseDouble(raw);
            if (!Double.isFinite(value) || value < 0.0d) {
                throw new IllegalArgumentException(
                        "Malformed MTN line " + lineNumber + ": " + key + " must be finite and >= 0");
            }
            return value;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(
                    "Malformed MTN line " + lineNumber + ": invalid value for " + key, failure);
        }
    }

    private static String renderMotion3Json(
            final double fps,
            final double duration,
            final double fadeInSeconds,
            final double fadeOutSeconds,
            final List<SimplifiedCurve> curves,
            final int totalSegments,
            final int totalPoints) {
        final StringBuilder sb = new StringBuilder(Math.max(512, totalPoints * 24));
        sb.append("{\n");
        sb.append("  \"Version\": 3,\n");
        sb.append("  \"Meta\": {\n");
        sb.append("    \"Duration\": ").append(formatDouble(duration)).append(",\n");
        sb.append("    \"Fps\": ").append(formatDouble(fps)).append(",\n");
        sb.append("    \"Loop\": true,\n");
        sb.append("    \"AreBeziersRestricted\": true,\n");
        sb.append("    \"CurveCount\": ").append(curves.size()).append(",\n");
        sb.append("    \"TotalSegmentCount\": ").append(totalSegments).append(",\n");
        sb.append("    \"TotalPointCount\": ").append(totalPoints).append(",\n");
        sb.append("    \"UserDataCount\": 0,\n");
        sb.append("    \"TotalUserDataSize\": 0,\n");
        sb.append("    \"FadeInTime\": ").append(formatDouble(fadeInSeconds)).append(",\n");
        sb.append("    \"FadeOutTime\": ").append(formatDouble(fadeOutSeconds)).append("\n");
        sb.append("  },\n");
        sb.append("  \"Curves\": [\n");
        for (int i = 0; i < curves.size(); i++) {
            final SimplifiedCurve curve = curves.get(i);
            sb.append("    {\n");
            sb.append("      \"Target\": \"").append(escapeJson(curve.target)).append("\",\n");
            sb.append("      \"Id\": \"").append(escapeJson(curve.id)).append("\",\n");
            if (curve.fadeInSeconds != null) {
                sb.append("      \"FadeInTime\": ")
                        .append(formatDouble(curve.fadeInSeconds))
                        .append(",\n");
            }
            if (curve.fadeOutSeconds != null) {
                sb.append("      \"FadeOutTime\": ")
                        .append(formatDouble(curve.fadeOutSeconds))
                        .append(",\n");
            }
            sb.append("      \"Segments\": [");
            for (int p = 0; p < curve.points.size(); p++) {
                final SamplePoint pt = curve.points.get(p);
                if (p == 0) {
                    sb.append(formatDouble(pt.time)).append(", ").append(formatDouble(pt.value));
                } else {
                    sb.append(", 0, ")
                            .append(formatDouble(pt.time))
                            .append(", ")
                            .append(formatDouble(pt.value));
                }
            }
            sb.append("]\n");
            sb.append("    }");
            if (i + 1 < curves.size()) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String formatDouble(final double value) {
        final double normalized = value == 0.0d ? 0.0d : value;
        if (Math.rint(normalized) == normalized && Math.abs(normalized) < 1e12d) {
            return String.format(Locale.ROOT, "%.1f", normalized);
        }
        final String formatted = String.format(Locale.ROOT, "%.6f", normalized);
        int end = formatted.length();
        while (end > 2 && formatted.charAt(end - 1) == '0' && formatted.charAt(end - 2) != '.') {
            end--;
        }
        return formatted.substring(0, end);
    }

    private static String escapeJson(final String value) {
        final StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private record RawCurve(String target, String id, double[] samples) {}

    private record SamplePoint(double time, double value) {}

    private record SimplifiedCurve(
            String target, String id, Double fadeInSeconds, Double fadeOutSeconds, List<SamplePoint> points) {}

    /**
     * Result of normalizing a legacy {@code .mtn} motion into Cubism 3 {@code .motion3.json}.
     *
     * @param motion3Json serialized Cubism 3 {@code .motion3.json} document
     * @param fps parsed frame rate in frames per second
     * @param duration total motion duration in seconds
     * @param curveCount number of emitted parameter and part opacity curves
     * @param totalPointCount total number of retained keyframes after simplification
     */
    @CubismEditor
    public record NormalizedMotion(
            String motion3Json, double fps, double duration, int curveCount, int totalPointCount) {

        /**
         * Validates normalized motion summary fields.
         *
         * @param motion3Json serialized Cubism 3 {@code .motion3.json} document
         * @param fps parsed frame rate in frames per second
         * @param duration total motion duration in seconds
         * @param curveCount number of emitted curves
         * @param totalPointCount total retained keyframes
         */
        public NormalizedMotion {
            motion3Json = Objects.requireNonNull(motion3Json, "motion3Json");
            if (motion3Json.isBlank()) {
                throw new IllegalArgumentException("motion3Json must not be blank");
            }
            if (!Double.isFinite(fps) || fps <= 0.0d) {
                throw new IllegalArgumentException("fps must be finite and > 0");
            }
            if (!Double.isFinite(duration) || duration < 0.0d) {
                throw new IllegalArgumentException("duration must be finite and >= 0");
            }
            if (curveCount < 0) {
                throw new IllegalArgumentException("curveCount must be >= 0");
            }
            if (totalPointCount < 0) {
                throw new IllegalArgumentException("totalPointCount must be >= 0");
            }
        }
    }
}
