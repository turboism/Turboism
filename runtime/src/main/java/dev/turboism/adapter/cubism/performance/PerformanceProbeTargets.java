package dev.turboism.adapter.cubism.performance;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Table-driven instrumentation targets for each admitted Cubism build.
 *
 * <p>Cubism ships obfuscated, so every owner, method name, and descriptor is data: the reviewed
 * {@code performance-probe} table states one row per generation, and the row's {@code kernel} value
 * selects which metric family that generation carries. A newly reviewed patch therefore declares
 * its own row instead of inheriting an inlined version range.</p>
 *
 * <p>Not instantiable.</p>
 */
public final class PerformanceProbeTargets {

    /** Reviewed table naming the admitted generations, their kernel, and their selectors. */
    private static final String TABLE = "performance-probe";

    /** Table value id naming the metric family a generation carries. */
    private static final String KERNEL = "kernel";

    /** Kernel id declaring the render-scene floor every reviewed generation shares. */
    private static final String RENDER_SCENE_KERNEL = "render-scene";

    /** Kernel id declaring the render, scene, and model-instance timing family. */
    private static final String FULL_KERNEL = "full";

    /** Suffix of the table value id naming a selector's host class. */
    private static final String OWNER_SUFFIX = "Owner";

    /** Suffix of the table value id naming a selector's host method. */
    private static final String METHOD_SUFFIX = "Method";

    /** Suffix of the table value id naming a selector's JVM method descriptor. */
    private static final String DESCRIPTOR_SUFFIX = "Descriptor";

    /** The render-scene floor the FPS counter and every generation share. */
    private static final List<MetricSelector> RENDER_SCENE =
            List.of(new MetricSelector(PerformanceProbeMetric.RENDER_SCENE, "renderScene"));

    /** The render, scene-traversal, and model-instance family a full kernel declares. */
    private static final List<MetricSelector> FULL = List.of(
            new MetricSelector(PerformanceProbeMetric.RENDER_SCENE, "renderScene"),
            new MetricSelector(PerformanceProbeMetric.MODELING_PRE_RENDER_UPDATE, "modelingPreRenderUpdate"),
            new MetricSelector(PerformanceProbeMetric.RENDER_SYSTEM, "renderSystem"),
            new MetricSelector(PerformanceProbeMetric.SCENE_TRAVERSAL, "sceneTraversal"),
            new MetricSelector(PerformanceProbeMetric.RENDERER_DISPATCH, "rendererDispatch"),
            new MetricSelector(PerformanceProbeMetric.UPDATE_MODEL_INSTANCES, "updateModelInstances"),
            new MetricSelector(PerformanceProbeMetric.REINIT_MODEL_INSTANCE_EXE, "reinitModelInstance"));

    /** Opt-in image-pipeline diagnostics, declared only by generations that carry them. */
    private static final List<MetricSelector> IMAGE_DIAGNOSTICS = List.of(
            new MetricSelector(PerformanceProbeMetric.IMAGE_DECODE, "imageDecode"),
            new MetricSelector(PerformanceProbeMetric.PNG_ENCODE, "pngEncode"),
            new MetricSelector(PerformanceProbeMetric.IMAGE_ARCHIVE, "imageArchive"),
            new MetricSelector(PerformanceProbeMetric.ATLAS_REBUILD, "atlasRebuild"),
            new MetricSelector(PerformanceProbeMetric.TEXTURE_REDRAW, "textureRedraw"));

    /** Core Cubism Editor workflow targets; absent selectors degrade safely per version. */
    private static final List<MetricSelector> CORE_WORKFLOWS = List.of(
            new MetricSelector(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, "workflowOpenModel"),
            new MetricSelector(PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME, "workflowExportRuntime"),
            new MetricSelector(PerformanceProbeMetric.WORKFLOW_OPEN_TEXTURE_ATLAS, "workflowOpenTextureAtlas"),
            new MetricSelector(PerformanceProbeMetric.WORKFLOW_ANIMATION_BAKING, "workflowAnimationBaking"));

    private PerformanceProbeTargets() {}

    /**
     * Resolves the timing targets one reviewed generation declares.
     *
     * @param cubismVersion declared reviewed Cubism Editor version
     * @param includeImageDiagnostics whether the caller also wants the image-pipeline diagnostics
     * @return the exact selectors that generation declares, in metric order
     * @throws IllegalStateException when the table declares an unknown kernel, or the generation
     *     does not declare a selector the requested family needs
     */
    public static List<PerformanceProbeMethodTransformer.Target> targetsFor(
            final String cubismVersion, final boolean includeImageDiagnostics) {
        return targetsFor(cubismVersion, includeImageDiagnostics, false);
    }

    /**
     * Resolves the timing targets one reviewed generation declares, optionally including image
     * diagnostics and/or core workflow latency hooks.
     *
     * <p>Core workflow selectors degrade safely: any workflow hook absent from the version's table
     * row is omitted rather than failing target resolution.</p>
     *
     * @param cubismVersion declared reviewed Cubism Editor version
     * @param includeImageDiagnostics whether the caller also wants the image-pipeline diagnostics
     * @param includeCoreWorkflows whether the caller also wants core workflow latency targets
     * @return the exact selectors that generation declares, in metric order
     * @throws IllegalStateException when the table declares an unknown kernel, or the generation
     *     does not declare a required kernel or image-diagnostic selector
     */
    public static List<PerformanceProbeMethodTransformer.Target> targetsFor(
            final String cubismVersion, final boolean includeImageDiagnostics, final boolean includeCoreWorkflows) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final List<MetricSelector> selectors = new ArrayList<>(kernelSelectors(cubismVersion));
        if (includeImageDiagnostics) {
            selectors.addAll(IMAGE_DIAGNOSTICS);
        }
        final List<PerformanceProbeMethodTransformer.Target> targets = new ArrayList<>(selectors.size());
        for (final MetricSelector selector : selectors) {
            targets.add(selector.target(id -> TargetClassTable.value(TABLE, cubismVersion, id)));
        }
        if (includeCoreWorkflows) {
            targets.addAll(coreWorkflowTargets(cubismVersion));
        }
        return List.copyOf(targets);
    }

    /**
     * Resolves all available core workflow latency targets for a Cubism Editor version.
     *
     * <p>Degrades safely across Cubism Editor versions: if the version is unreviewed or omits one
     * or more workflow selectors, only the available selectors are returned (or an empty list).</p>
     *
     * @param cubismVersion Cubism Editor version string
     * @return available core workflow instrumentation targets, in metric order
     */
    public static List<PerformanceProbeMethodTransformer.Target> coreWorkflowTargets(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final Map<String, String> values;
        try {
            values = TargetClassTable.values(TABLE, cubismVersion);
        } catch (IllegalStateException absentVersion) {
            return List.of();
        }
        return coreWorkflowTargetsFrom(values);
    }

    /**
     * Resolves core workflow targets from a raw table value map, skipping any incomplete selector.
     *
     * @param values per-version table values
     * @return available core workflow targets in metric order
     */
    static List<PerformanceProbeMethodTransformer.Target> coreWorkflowTargetsFrom(final Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        final List<PerformanceProbeMethodTransformer.Target> targets = new ArrayList<>(CORE_WORKFLOWS.size());
        for (final MetricSelector selector : CORE_WORKFLOWS) {
            final String owner = values.get(selector.idPrefix() + OWNER_SUFFIX);
            final String method = values.get(selector.idPrefix() + METHOD_SUFFIX);
            final String descriptor = values.get(selector.idPrefix() + DESCRIPTOR_SUFFIX);
            if (owner == null
                    || owner.isBlank()
                    || method == null
                    || method.isBlank()
                    || descriptor == null
                    || descriptor.isBlank()) {
                continue;
            }
            targets.add(new PerformanceProbeMethodTransformer.Target(owner, method, descriptor, selector.metric()));
        }
        return List.copyOf(targets);
    }

    /**
     * Resolves the render-scene selector for one reviewed generation.
     *
     * @param cubismVersion declared reviewed Cubism Editor version
     * @return the single render-scene selector that generation declares
     */
    public static List<PerformanceProbeMethodTransformer.Target> renderSceneTargets(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final List<PerformanceProbeMethodTransformer.Target> targets = new ArrayList<>(RENDER_SCENE.size());
        for (final MetricSelector selector : RENDER_SCENE) {
            targets.add(selector.target(id -> TargetClassTable.value(TABLE, cubismVersion, id)));
        }
        return List.copyOf(targets);
    }

    /**
     * Resolves the baseline render-scene floor selector shared across reviewed generations.
     *
     * @return the single render-scene selector the reviewed baseline row declares
     */
    public static List<PerformanceProbeMethodTransformer.Target> renderSceneFloor() {
        final List<PerformanceProbeMethodTransformer.Target> targets = new ArrayList<>(RENDER_SCENE.size());
        for (final MetricSelector selector : RENDER_SCENE) {
            targets.add(selector.target(id -> TargetClassTable.baselineValue(TABLE, id)));
        }
        return List.copyOf(targets);
    }

    /**
     * Reads the metric family one generation declares.
     *
     * @param cubismVersion declared reviewed Cubism Editor version
     * @return the selectors of that generation's kernel
     * @throws IllegalStateException when the row declares a kernel this class does not know
     */
    private static List<MetricSelector> kernelSelectors(final String cubismVersion) {
        final String kernel = TargetClassTable.value(TABLE, cubismVersion, KERNEL);
        if (RENDER_SCENE_KERNEL.equals(kernel)) {
            return RENDER_SCENE;
        }
        if (FULL_KERNEL.equals(kernel)) {
            return FULL;
        }
        throw new IllegalStateException(
                "performance-probe table declares unknown kernel '" + kernel + "' for version " + cubismVersion);
    }

    /**
     * One metric and the table value prefix that names its host member.
     *
     * @param metric the metric the woven probes report
     * @param idPrefix prefix of the three table value ids naming owner, method, and descriptor
     */
    private record MetricSelector(PerformanceProbeMetric metric, String idPrefix) {

        /**
         * Builds the target from the three table facts this selector names.
         *
         * @param lookup resolves one table value id to its declared string
         * @return the exact instrumentation target
         */
        PerformanceProbeMethodTransformer.Target target(final Function<String, String> lookup) {
            return new PerformanceProbeMethodTransformer.Target(
                    lookup.apply(idPrefix + OWNER_SUFFIX),
                    lookup.apply(idPrefix + METHOD_SUFFIX),
                    lookup.apply(idPrefix + DESCRIPTOR_SUFFIX),
                    metric);
        }
    }
}
