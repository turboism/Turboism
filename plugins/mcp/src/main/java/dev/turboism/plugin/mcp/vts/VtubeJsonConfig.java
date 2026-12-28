package dev.turboism.plugin.mcp.vts;

import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Parser and deterministic 60Hz mapper for VTube Studio {@code .vtube.json} configuration files.
 */
public final class VtubeJsonConfig {

    /** Hard byte cap for inline or grant-backed {@code .vtube.json} payloads (4 MiB). */
    public static final int MAX_VTUBE_JSON_BYTES = 4 * 1024 * 1024;

    private final String name;
    private final String modelId;
    private final List<ParameterSetting> parameterSettings;

    private VtubeJsonConfig(final String name, final String modelId, final List<ParameterSetting> parameterSettings) {
        this.name = name;
        this.modelId = modelId;
        this.parameterSettings = List.copyOf(parameterSettings);
    }

    /**
     * Parses a {@code .vtube.json} UTF-8 payload.
     *
     * @param bytes raw UTF-8 JSON bytes
     * @return parsed configuration
     */
    public static VtubeJsonConfig parse(final byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_VTUBE_JSON_BYTES) {
            throw new IllegalArgumentException(
                    "vtube.json payload must be non-empty and at most " + MAX_VTUBE_JSON_BYTES + " bytes");
        }
        final Map<String, ?> root = Json.parseObject(bytes);
        final String name = stringOrDefault(root.get("Name"), "");
        final String modelId = stringOrDefault(root.get("ModelID"), "");
        final Object rawSettings = root.get("ParameterSettings");
        if (!(rawSettings instanceof List<?> list)) {
            throw new IllegalArgumentException("vtube.json must contain a ParameterSettings array");
        }
        final List<ParameterSetting> settings = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("ParameterSettings[" + i + "] must be an object");
            }
            final String input = stringOrDefault(map.get("Input"), "");
            final String outputLive2D = stringOrDefault(map.get("OutputLive2D"), "");
            if (input.isBlank() || outputLive2D.isBlank()) {
                continue;
            }
            final boolean inverted = booleanOrDefault(map.get("Inverted"), false);
            final double outLower = doubleOrDefault(map.get("OutputRangeLower"), -1.0);
            final double outUpper = doubleOrDefault(map.get("OutputRangeUpper"), 1.0);
            settings.add(new ParameterSetting(
                    stringOrDefault(map.get("Name"), outputLive2D),
                    input,
                    outputLive2D,
                    doubleOrDefault(map.get("InputRangeLower"), -1.0),
                    doubleOrDefault(map.get("InputRangeUpper"), 1.0),
                    inverted ? outUpper : outLower,
                    inverted ? outLower : outUpper,
                    doubleOrDefault(map.get("Smoothing"), 0.0),
                    booleanOrDefault(map.get("ClampInput"), true),
                    booleanOrDefault(map.get("ClampOutput"), true),
                    booleanOrDefault(map.get("UseBlinking"), false),
                    booleanOrDefault(map.get("UseBreathing"), false),
                    doubleOrDefault(map.get("InputWeight"), 1.0)));
        }
        if (settings.isEmpty()) {
            throw new IllegalArgumentException(
                    "vtube.json ParameterSettings has no valid Input->OutputLive2D bindings");
        }
        return new VtubeJsonConfig(name, modelId, settings);
    }

    /**
     * Parses a {@code .vtube.json} string payload.
     *
     * @param json JSON text
     * @return parsed configuration
     */
    public static VtubeJsonConfig parse(final String json) {
        Objects.requireNonNull(json, "json");
        return parse(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Returns the configuration display name.
     *
     * @return configuration name
     */
    public String name() {
        return name;
    }

    /**
     * Returns the VTube Studio model identifier declared in the config.
     *
     * @return model identifier
     */
    public String modelId() {
        return modelId;
    }

    /**
     * Returns the immutable list of parsed parameter settings.
     *
     * @return parameter settings
     */
    public List<ParameterSetting> parameterSettings() {
        return parameterSettings;
    }

    /**
     * Creates a stateful 60Hz mapper instance for executing one deterministic scenario.
     *
     * @param parameterOverrides optional map from canonical parameter ID to model-specific parameter ID
     * @return stateful mapper
     */
    public Mapper newMapper(final Map<String, String> parameterOverrides) {
        return new Mapper(parameterSettings, parameterOverrides == null ? Map.of() : parameterOverrides);
    }

    private static String stringOrDefault(final Object raw, final String fallback) {
        return raw instanceof String text ? text : fallback;
    }

    private static double doubleOrDefault(final Object raw, final double fallback) {
        if (raw instanceof Number num) {
            final double v = num.doubleValue();
            return Double.isFinite(v) ? v : fallback;
        }
        return fallback;
    }

    private static boolean booleanOrDefault(final Object raw, final boolean fallback) {
        return raw instanceof Boolean flag ? flag.booleanValue() : fallback;
    }

    /** One {@code ParameterSettings} entry from a {@code .vtube.json} file. */
    public record ParameterSetting(
            String name,
            String input,
            String outputLive2D,
            double inputRangeLower,
            double inputRangeUpper,
            double outputRangeLower,
            double outputRangeUpper,
            double smoothing,
            boolean clampInput,
            boolean clampOutput,
            boolean useBlinking,
            boolean useBreathing,
            double inputWeight) {

        /**
         * Maps one raw input sample into the Live2D output range (prior to temporal filtering).
         *
         * @param rawInput raw face-tracking input value
         * @return linearly mapped Live2D parameter value
         */
        public double mapLinear(final double rawInput) {
            double x = rawInput;
            final double inMin = Math.min(inputRangeLower, inputRangeUpper);
            final double inMax = Math.max(inputRangeLower, inputRangeUpper);
            if (clampInput) {
                x = Math.max(inMin, Math.min(inMax, x));
            }
            final double denom = inputRangeUpper - inputRangeLower;
            final double t = Math.abs(denom) <= 1.0E-9 ? 0.0 : (x - inputRangeLower) / denom;
            double out = outputRangeLower + t * (outputRangeUpper - outputRangeLower);
            if (clampOutput) {
                final double outMin = Math.min(outputRangeLower, outputRangeUpper);
                final double outMax = Math.max(outputRangeLower, outputRangeUpper);
                out = Math.max(outMin, Math.min(outMax, out));
            }
            return out;
        }
    }

    /** Stateful 60Hz VTS input-to-Live2D parameter mapper backed by per-binding {@link OneEuroFilter}s. */
    public static final class Mapper {
        private final List<ParameterSetting> settings;
        private final List<OneEuroFilter> filters;
        private final Map<String, String> overrides;

        Mapper(final List<ParameterSetting> settings, final Map<String, String> overrides) {
            this.settings = List.copyOf(settings);
            this.overrides = Map.copyOf(overrides);
            this.filters = new ArrayList<>(settings.size());
            for (final ParameterSetting setting : settings) {
                this.filters.add(OneEuroFilter.fromVtsSmoothing(setting.smoothing()));
            }
        }

        /** Resets all internal filter states. */
        public void reset() {
            for (final OneEuroFilter filter : filters) {
                filter.reset();
            }
        }

        /**
         * Advances all parameter bindings by one deterministic 60Hz frame.
         *
         * @param rawInputs raw VTS tracking inputs keyed by VTS input name (e.g. {@code FaceAngleY}, {@code MouthOpen})
         * @return mapped Live2D output parameter values keyed by resolved Live2D parameter ID
         */
        public Map<String, Double> step(final Map<String, Double> rawInputs) {
            final Map<String, Double> weightedSum = new LinkedHashMap<>();
            final Map<String, Double> weightTotals = new LinkedHashMap<>();
            for (int i = 0; i < settings.size(); i++) {
                final ParameterSetting setting = settings.get(i);
                final double raw = rawInputs.getOrDefault(setting.input(), defaultRawForInput(setting));
                final double mapped = setting.mapLinear(raw);
                final double filtered = filters.get(i).filter(mapped);
                final String targetParam = resolveTargetId(setting.outputLive2D());
                final double weight = setting.inputWeight() <= 0.0 ? 1.0 : setting.inputWeight();
                weightedSum.merge(targetParam, filtered * weight, Double::sum);
                weightTotals.merge(targetParam, weight, Double::sum);
            }
            final Map<String, Double> outputs = new LinkedHashMap<>(weightedSum.size() * 2);
            for (final Map.Entry<String, Double> entry : weightedSum.entrySet()) {
                final double totalWeight = weightTotals.getOrDefault(entry.getKey(), 1.0);
                outputs.put(entry.getKey(), totalWeight <= 0.0 ? entry.getValue() : entry.getValue() / totalWeight);
            }
            return outputs;
        }

        private String resolveTargetId(final String live2dId) {
            return overrides.getOrDefault(live2dId, live2dId);
        }

        private static double defaultRawForInput(final ParameterSetting setting) {
            final String input = setting.input();
            if ("EyeOpenLeft".equals(input) || "EyeOpenRight".equals(input)) {
                return 1.0;
            }
            return 0.0;
        }
    }
}
