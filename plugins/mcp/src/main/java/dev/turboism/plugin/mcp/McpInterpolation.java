package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpInterpolationSchemas.*;

import dev.turboism.sdk.cubism.model.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;

/** Owns one scan. Only immutable values and raster data cross the host boundary. */
final class McpInterpolation {
    private static final int DEFAULT_DIMENSION = 768, MAX_KEYS = 4096;
    private static final String
            BAD = "Invalid sampling combination or range. Use distinct axes, ordered keys and finite in-range values.",
            TOO_MANY = "Sample budget exceeded. Narrow the interval or reduce count, refinement or resolution.",
            NO_KEYS = "At least two binding keys are required. Use uniform with explicit endpoints for other ranges.",
            RELEASED = "RELEASED",
            REJECTED = "NOT_CAPTURED",
            TOO_LARGE = "IMAGE_BUDGET_EXCEEDED",
            REDUCE_SIZE =
                    "Reduce resolution or request fewer image formats. Inspect the transaction receipt before another scan.",
            KEY_MARK = "K ",
            FAILED = "ENCODING_FAILED",
            INCOMPLETE = "INCOMPLETE",
            READY = "READY",
            VALUE = "value";
    private static final List<String> RECEIPT_FIELDS = List.of(
            OK, OP_ID, STATUS, RESTORED, TX, RECEIPT, FAILURE, DIAGNOSTIC, FAILED_INDEX, REQUESTED, BASELINE, ERROR);
    final List<String> axes = new ArrayList<>();
    final List<McpPoseGridDomain.Pose> poses = new ArrayList<>();
    final List<BufferedImage> images = new ArrayList<>();
    final Set<String> formats = new LinkedHashSet<>();
    final Set<ParameterBindingTarget> bindings = new LinkedHashSet<>();
    final Map<String, Float> fixed = new LinkedHashMap<>();
    private final List<Double> order = new ArrayList<>();
    private final Set<String> refined = new HashSet<>();
    private Set<Float> keysInRange = Set.of();
    int width, height, columns, initialCount, limit;
    String mode, region;
    double padding;
    McpRenderDomain.Crop crop;
    private boolean knownBindings = true;
    private McpInterpolationIsolation isolation;

    @SuppressWarnings("unchecked")
    void prepare(Map<String, Object> args, CubismModel model) {
        var sampling = (Map<String, Object>) args.getOrDefault(SAMPLE, Map.of());
        var area = (Map<String, Object>) args.getOrDefault(REGION, Map.of());
        mode = (String) sampling.getOrDefault(MODE, KEYS);
        region = (String) area.getOrDefault(MODE, AFFECTED);
        padding = McpDomainSupport.number(area.getOrDefault(PADDING, DEFAULT_PADDING));
        if (padding < 0 || padding > 1) throw new IllegalArgumentException(BAD);
        var outputs = (List<String>) args.getOrDefault(OUTPUT, List.of(SHEET));
        formats.addAll(outputs);
        if (formats.size() != outputs.size()) throw new IllegalArgumentException(BAD);
        boolean matrix = MATRIX.equals(mode), two = matrix || PATH.equals(mode);
        if (two != args.containsKey(SECOND)
                || (!two && (sampling.containsKey(SECOND_FROM) || sampling.containsKey(SECOND_TO)))
                || (KEYS.equals(mode) ? sampling.containsKey(COUNT) : sampling.containsKey(STEPS)))
            throw new IllegalArgumentException(BAD);
        axes.add(McpDomainSupport.text(args.get(PARAM), MAX_ID));
        if (two) axes.add(McpDomainSupport.text(args.get(SECOND), MAX_ID));
        if (new HashSet<>(axes).size() != axes.size()) throw new IllegalArgumentException(BAD);
        var constants = (Map<String, Object>) args.getOrDefault(FIXED, Map.of());
        if (constants.size() + axes.size() > McpPoseGridDomain.MAX_AXES) throw new IllegalArgumentException(BAD);
        constants.forEach((key, val) -> {
            if (axes.contains(key)) throw new IllegalArgumentException(BAD);
            fixed.put(McpDomainSupport.text(key, MAX_ID), (float) McpDomainSupport.number(val));
        });
        var parameters = model.parameters().all();
        var primary = axis(parameters, axes.get(0));
        var secondary = two ? axis(parameters, axes.get(1)) : null;
        int count = McpDomainSupport.integer(sampling.getOrDefault(COUNT, DEFAULT_COUNT));
        int refine = McpDomainSupport.integer(sampling.getOrDefault(REFINE, 0));
        if (matrix && (count > MAX_SIDE || refine != 0)) throw new IllegalArgumentException(BAD);
        if (KEYS.equals(mode)) {
            var keys = new TreeSet<Float>();
            for (var binding : primaryBindings) for (var point : binding.points()) keys.add(point.value());
            if (keys.isEmpty()) {
                var declared = primary.keyValues();
                if (declared.size() > MAX_KEYS) throw new IllegalArgumentException(TOO_MANY);
                for (int i = 0; i < declared.size(); i++) keys.add(declared.get(i));
            }
            if (keys.size() < 2) throw new IllegalArgumentException(NO_KEYS);
            float first = number(sampling, FROM, keys.first()), last = number(sampling, TO, keys.last());
            if (!keys.contains(first) || !keys.contains(last) || first >= last) throw new IllegalArgumentException(BAD);
            var selected = keys.subSet(first, true, last, true);
            int steps = McpDomainSupport.integer(sampling.getOrDefault(STEPS, DEFAULT_COUNT));
            if ((long) (selected.size() - 1) * (steps - 1) + 1 + refine > MAX_SAMPLES)
                throw new IllegalArgumentException(TOO_MANY);
            keysInRange = new LinkedHashSet<>(selected);
            float prior = first;
            add(first, null);
            for (float next : selected.tailSet(first, false)) {
                for (int i = 1; i < steps; i++) add(lerp(prior, next, i, steps), null);
                prior = next;
            }
        } else {
            float a = number(sampling, FROM, primary.getMinimumValue()),
                    b = number(sampling, TO, primary.getMaximumValue());
            float c = two ? number(sampling, SECOND_FROM, secondary.getMinimumValue()) : 0;
            float d = two ? number(sampling, SECOND_TO, secondary.getMaximumValue()) : 0;
            if (a == b || two && c == d) throw new IllegalArgumentException(BAD);
            for (int row = 0; row < (matrix ? count : 1); row++)
                for (int i = 0; i < count; i++) {
                    add(lerp(a, b, i, count), two ? lerp(c, d, matrix ? row : i, count) : null);
                }
        }
        initialCount = poses.size();
        limit = initialCount + refine;
        if (limit > MAX_SAMPLES || formats.contains(FRAMES) && limit > MAX_FRAMES || refine >= initialCount)
            throw new IllegalArgumentException(TOO_MANY);
        columns = matrix ? count : (int) Math.ceil(Math.sqrt(limit));
        int side = Math.min(DEFAULT_DIMENSION, (int) Math.sqrt(McpPoseGridDomain.MAX_TOTAL_PIXELS / limit));
        width = McpRenderDomain.dimension(args.getOrDefault(WIDTH, side));
        height = McpRenderDomain.dimension(args.getOrDefault(HEIGHT, side));
        if ((long) width * height * limit > McpPoseGridDomain.MAX_TOTAL_PIXELS)
            throw new IllegalArgumentException(TOO_MANY);
        if (args.containsKey(CROP)) crop = McpRenderDomain.crop(args.get(CROP), width, height);
        if (ISOLATED.equals(region)) {
            if (crop != null || refine > 0 || !knownBindings || bindings.isEmpty() || width != height)
                throw new IllegalArgumentException(BAD);
            isolation = new McpInterpolationIsolation(model, bindings, limit);
        }
    }

    private List<ParameterBinding> primaryBindings = List.of();

    private Parameter axis(List<Parameter> parameters, String id) {
        var p = parameters.stream()
                .filter(item -> id.equals(item.id().value()))
                .findFirst()
                .orElseThrow();
        try {
            var rows = p.getParameterBindings();
            if (id.equals(axes.get(0))) primaryBindings = rows;
            for (var binding : rows) bindings.add(binding.target());
        } catch (UnsupportedOperationException unavailable) {
            knownBindings = false;
        }
        return p;
    }

    private static float number(Map<String, Object> args, String key, float fallback) {
        return (float) McpDomainSupport.number(args.getOrDefault(key, fallback));
    }

    private static float lerp(float a, float b, int i, int count) {
        return i == count - 1 ? b : (float) (a + ((double) b - a) * i / (count - 1));
    }

    private void add(float x, Float y) {
        var values = new LinkedHashMap<>(fixed);
        values.put(axes.get(0), x);
        if (y != null) values.put(axes.get(1), y);
        if (poses.stream().anyMatch(p -> p.values().equals(values))) throw new IllegalArgumentException(BAD);
        order.add((double) poses.size());
        poses.add(new McpPoseGridDomain.Pose(Integer.toString(poses.size()), Map.copyOf(values)));
    }

    void capture(CubismModel model) {
        var raster = model.renderPixels(width, height);
        if (raster.width() != width || raster.height() != height) throw new IllegalStateException(BAD);
        if (isolation != null) {
            isolation.capture(model);
            return;
        }
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, raster.argb(), 0, width);
        images.add(image);
        if (images.size() == initialCount && limit > initialCount) refine();
    }

    private void refine() {
        var differences = new ArrayList<Integer>();
        for (int i = 1; i < initialCount; i++)
            differences.add(McpInterpolationImages.difference(images.get(i - 1), images.get(i), crop, null));
        var indices = new ArrayList<Integer>();
        for (int i = 0; i < differences.size(); i++) indices.add(i);
        indices.sort(Comparator.comparingInt((Integer i) -> differences.get(i)).reversed());
        for (int i : indices) {
            if (poses.size() >= limit) break;
            var start = poses.get(i).values();
            var end = poses.get(i + 1).values();
            var values = new LinkedHashMap<>(fixed);
            for (var key : axes) values.put(key, lerp(start.get(key), end.get(key), 1, 3));
            if (values.equals(start) || values.equals(end)) continue;
            String label = Integer.toString(poses.size());
            refined.add(label);
            poses.add(new McpPoseGridDomain.Pose(label, Map.copyOf(values)));
            order.add(i + 0.5);
        }
    }

    Map<String, Object> finish(Map<String, Object> raw) {
        var scan = (Map<?, ?>) raw.get("structuredContent");
        var out = new LinkedHashMap<String, Object>();
        for (var field : RECEIPT_FIELDS) if (scan.containsKey(field)) out.put(field, scan.get(field));
        if (!Boolean.TRUE.equals(scan.get(OK)) || poses.isEmpty()) {
            out.put(EVIDENCE, scan.containsKey(ERROR) ? REJECTED : poses.isEmpty() ? RELEASED : INCOMPLETE);
            if (poses.isEmpty() && Boolean.TRUE.equals(out.get(OK))) out.put(OK, false);
            return McpPoseGridDomain.envelope(out, List.of());
        }
        out.put(AXES, List.copyOf(axes));
        if (!keysInRange.isEmpty()) out.put(KEY_VALUES, List.copyOf(keysInRange));
        out.put(MODE, mode);
        out.put(BINDINGS, knownBindings ? bindings.size() : null);
        out.put(
                FIXED,
                fixed.entrySet().stream()
                        .map(e -> Map.of(PARAM, e.getKey(), VALUE, e.getValue()))
                        .toList());
        out.put(REQUESTED, poses.size());
        try {
            if (isolation != null) images.addAll(isolation.render(width, padding));
            if (images.size() != poses.size()) throw new IllegalStateException(INCOMPLETE);
            var indices = new ArrayList<Integer>();
            for (int i = 0; i < poses.size(); i++) indices.add(i);
            indices.sort(Comparator.comparingDouble(order::get));
            var cells = new ArrayList<Map<String, Object>>();
            var ordered = new ArrayList<BufferedImage>();
            var labels = new ArrayList<String>();
            for (int i : indices) {
                var pose = poses.get(i);
                var values = axes.stream().map(pose.values()::get).toList();
                cells.add(Map.of(INDEX, cells.size(), VALUES, values, REFINED, refined.contains(pose.label())));
                labels.add(keysInRange.contains(values.get(0)) ? KEY_MARK + values : values.toString());
                ordered.add(images.get(i));
            }
            out.put(CELLS, cells);
            var evidence = new LinkedHashMap<>(out);
            var blocks = McpInterpolationImages.build(this, ordered, labels, evidence);
            evidence.put(EVIDENCE, READY);
            return McpPoseGridDomain.envelope(evidence, blocks);
        } catch (IOException | RuntimeException failure) {
            out.put(OK, false);
            boolean budget = failure instanceof McpInterpolationImages.BudgetExceeded;
            out.put(EVIDENCE, budget ? TOO_LARGE : FAILED);
            if (budget) out.put(ERROR, Map.of("code", TOO_LARGE, "message", REDUCE_SIZE));
            return McpPoseGridDomain.envelope(out, List.of());
        }
    }
}
