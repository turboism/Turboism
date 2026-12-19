package dev.turboism.plugin.turbomesh.algorithm;

import dev.turboism.plugin.declarativemesh.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine.SolveResult;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe.ConcentricRadialSpec;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe.FeatureAnchoredPatchSpec;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe.MedialAxisStripSpec;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe.TopologyPrimitive;
import dev.turboism.plugin.declarativemesh.MeshTopologyValidator.QualityReport;
import dev.turboism.plugin.declarativemesh.SilhouetteAnalyzer;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshCompute;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.CancellationToken;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;

/**
 * Semantic declarative topology placement published as a custom auto-mesh algorithm.
 *
 * <p>Solves ArtMesh vertices in four decoupled coordinate frames (Crop UV, Intrinsic Frame,
 * Canvas Pixel, and Cubism Model/UV) using deterministic polar-radial, medial-axis strip,
 * contour-offset grid, and feature-anchored patch solvers. Callers can drive it via interactive
 * Editor controls or pass a Schema v1 JSON recipe verbatim via {@code recipeJson}.
 */
public final class SemanticTopologyAlgorithm {

    /** Stable algorithm identifier stored by the Editor auto-mesh registry. */
    public static final String ID = "turbo-mesh.semantic";

    /** Reason code reported when the ArtMesh exposes no texture pixels. */
    public static final String REASON_NO_TEXTURE = "no-texture";

    /** Reason code reported when recipe parsing or geometric solving fails. */
    public static final String REASON_PLANNING_FAILED = "planning-failed";

    /** Reason code reported when the solved mesh fails pre-write manifold validation. */
    public static final String REASON_QUALITY_GATE = "quality-gate";

    /** Option token that automatically selects a primitive from silhouette geometry. */
    public static final String TOPOLOGY_AUTO = "auto";

    /** Parameter identifiers matching the registered descriptor schema. */
    static final String PARAMETER_TOPOLOGY = "topology";

    static final String PARAMETER_OUTER_MARGIN_PX = "outerMarginPx";
    static final String PARAMETER_ALPHA_THRESHOLD = "alphaThreshold";
    static final String PARAMETER_RADIAL_RINGS = "radialRings";
    static final String PARAMETER_STRIP_LENGTH_SEGMENTS = "stripLengthSegments";
    static final String PARAMETER_STRIP_CROSS_COLUMNS = "stripCrossColumns";
    static final String PARAMETER_GRID_INSET_RINGS = "gridInsetRings";
    static final String PARAMETER_GRID_RELAXATION = "gridRelaxation";
    static final String PARAMETER_MAX_VERTICES = "maxVertices";
    static final String PARAMETER_RECIPE_JSON = "recipeJson";

    private static final String KEY_PREFIX = "turbo-mesh.algorithm.semantic.";
    private static final String NAME_KEY = KEY_PREFIX + "name";
    private static final String DESCRIPTION_KEY = KEY_PREFIX + "description";
    private static final String NO_TEXTURE_KEY = KEY_PREFIX + "rejected.no-texture";
    private static final String PLANNING_FAILED_KEY = KEY_PREFIX + "rejected.planning-failed";
    private static final String QUALITY_GATE_KEY = KEY_PREFIX + "rejected.quality-gate";
    private static final String PRESET_AUTO_KEY = KEY_PREFIX + "preset.auto";
    private static final String PRESET_RADIAL_KEY = KEY_PREFIX + "preset.radial";
    private static final String PRESET_STRIP_KEY = KEY_PREFIX + "preset.strip";
    private static final String PRESET_CLOTH_KEY = KEY_PREFIX + "preset.cloth";

    private static final double OUTER_MARGIN_STEP = 0.5;
    private static final int OUTER_MARGIN_DECIMALS = 1;
    private static final int UNIT_STEP = 1;
    private static final int RADIAL_RINGS_MIN = 1;
    private static final int RADIAL_RINGS_MAX = 8;
    private static final int RADIAL_RINGS_DEFAULT = 3;
    private static final double RADIAL_RING_START = 0.25;
    private static final double RADIAL_RING_END = 0.86;
    private static final double RADIAL_RING_SINGLE = 0.55;
    private static final double RATIO_ROUND_SCALE = 1000.0;
    private static final int STRIP_CROSS_MIN = 2;
    private static final int STRIP_CROSS_MAX = 9;
    private static final int STRIP_CROSS_DEFAULT = 3;
    private static final int GRID_INSET_MIN = 0;
    private static final int GRID_INSET_MAX = 6;
    private static final int GRID_RELAX_MIN = 0;
    private static final int GRID_RELAX_MAX = 8;
    private static final int MAX_VERTICES_MIN = 64;
    private static final int MAX_VERTICES_STEP = 64;
    private static final int RECIPE_JSON_MAX_LENGTH = 4096;
    private static final int MIN_SOLVE_PADDING_PX = 8;
    private static final int MARGIN_PADDING_SLACK_PX = 6;
    private static final String VIOLATION_DELIMITER = "; ";
    private static final boolean SUPPORTS_MULTI_KEYFORM = false;

    private SemanticTopologyAlgorithm() {}

    /**
     * Builds the semantic auto-mesh algorithm declaration for one plugin generation.
     *
     * @param localization plugin catalog resolving localized names, parameter labels, and presets
     * @return algorithm declaration ready for registration
     */
    public static AutoMeshAlgorithm create(final PluginLocalization localization) {
        final List<AlgorithmParameterDescriptor> parameters = parameters(localization);
        return new AutoMeshAlgorithm(
                ID,
                localization.text(NAME_KEY),
                localization.text(DESCRIPTION_KEY),
                parameters,
                presets(localization),
                SUPPORTS_MULTI_KEYFORM,
                new SemanticCompute(localization, parameters));
    }

    private static String labelKey(final String parameterId) {
        return KEY_PREFIX + "parameter." + parameterId + ".label";
    }

    private static String descriptionKey(final String parameterId) {
        return KEY_PREFIX + "parameter." + parameterId + ".description";
    }

    private static String optionKey(final String wireToken) {
        return KEY_PREFIX + "option.topology." + wireToken.replace('_', '-');
    }

    private static List<AlgorithmParameterDescriptor> parameters(final PluginLocalization localization) {
        final List<AlgorithmParameterDescriptor.EnumParameter.Option> topologyOptions = List.of(
                new AlgorithmParameterDescriptor.EnumParameter.Option(
                        TOPOLOGY_AUTO, localization.text(optionKey(TOPOLOGY_AUTO))),
                new AlgorithmParameterDescriptor.EnumParameter.Option(
                        TopologyPrimitive.CONCENTRIC_RADIAL.wireName(),
                        localization.text(optionKey(TopologyPrimitive.CONCENTRIC_RADIAL.wireName()))),
                new AlgorithmParameterDescriptor.EnumParameter.Option(
                        TopologyPrimitive.MEDIAL_AXIS_STRIP.wireName(),
                        localization.text(optionKey(TopologyPrimitive.MEDIAL_AXIS_STRIP.wireName()))),
                new AlgorithmParameterDescriptor.EnumParameter.Option(
                        TopologyPrimitive.CONTOUR_OFFSET_GRID.wireName(),
                        localization.text(optionKey(TopologyPrimitive.CONTOUR_OFFSET_GRID.wireName()))),
                new AlgorithmParameterDescriptor.EnumParameter.Option(
                        TopologyPrimitive.FEATURE_ANCHORED_PATCH.wireName(),
                        localization.text(optionKey(TopologyPrimitive.FEATURE_ANCHORED_PATCH.wireName()))));
        return List.of(
                new AlgorithmParameterDescriptor.EnumParameter(
                        PARAMETER_TOPOLOGY,
                        localization.text(labelKey(PARAMETER_TOPOLOGY)),
                        localization.text(descriptionKey(PARAMETER_TOPOLOGY)),
                        topologyOptions,
                        TOPOLOGY_AUTO),
                new AlgorithmParameterDescriptor.DoubleParameter(
                        PARAMETER_OUTER_MARGIN_PX,
                        localization.text(labelKey(PARAMETER_OUTER_MARGIN_PX)),
                        localization.text(descriptionKey(PARAMETER_OUTER_MARGIN_PX)),
                        DeclarativeMeshRecipe.MIN_OUTER_MARGIN_PX,
                        DeclarativeMeshRecipe.MAX_OUTER_MARGIN_PX,
                        OUTER_MARGIN_STEP,
                        OUTER_MARGIN_DECIMALS,
                        DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_ALPHA_THRESHOLD,
                        localization.text(labelKey(PARAMETER_ALPHA_THRESHOLD)),
                        localization.text(descriptionKey(PARAMETER_ALPHA_THRESHOLD)),
                        DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                        DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD,
                        UNIT_STEP,
                        DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_RADIAL_RINGS,
                        localization.text(labelKey(PARAMETER_RADIAL_RINGS)),
                        localization.text(descriptionKey(PARAMETER_RADIAL_RINGS)),
                        RADIAL_RINGS_MIN,
                        RADIAL_RINGS_MAX,
                        UNIT_STEP,
                        RADIAL_RINGS_DEFAULT),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_STRIP_LENGTH_SEGMENTS,
                        localization.text(labelKey(PARAMETER_STRIP_LENGTH_SEGMENTS)),
                        localization.text(descriptionKey(PARAMETER_STRIP_LENGTH_SEGMENTS)),
                        MedialAxisStripSpec.MIN_LENGTH_SEGMENTS,
                        MedialAxisStripSpec.MAX_LENGTH_SEGMENTS,
                        UNIT_STEP,
                        MedialAxisStripSpec.DEFAULT_LENGTH_SEGMENTS),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_STRIP_CROSS_COLUMNS,
                        localization.text(labelKey(PARAMETER_STRIP_CROSS_COLUMNS)),
                        localization.text(descriptionKey(PARAMETER_STRIP_CROSS_COLUMNS)),
                        STRIP_CROSS_MIN,
                        STRIP_CROSS_MAX,
                        UNIT_STEP,
                        STRIP_CROSS_DEFAULT),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_GRID_INSET_RINGS,
                        localization.text(labelKey(PARAMETER_GRID_INSET_RINGS)),
                        localization.text(descriptionKey(PARAMETER_GRID_INSET_RINGS)),
                        GRID_INSET_MIN,
                        GRID_INSET_MAX,
                        UNIT_STEP,
                        ContourOffsetGridSpec.DEFAULT_INSET_RINGS),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_GRID_RELAXATION,
                        localization.text(labelKey(PARAMETER_GRID_RELAXATION)),
                        localization.text(descriptionKey(PARAMETER_GRID_RELAXATION)),
                        GRID_RELAX_MIN,
                        GRID_RELAX_MAX,
                        UNIT_STEP,
                        ContourOffsetGridSpec.DEFAULT_RELAXATION_ITERATIONS),
                new AlgorithmParameterDescriptor.IntParameter(
                        PARAMETER_MAX_VERTICES,
                        localization.text(labelKey(PARAMETER_MAX_VERTICES)),
                        localization.text(descriptionKey(PARAMETER_MAX_VERTICES)),
                        MAX_VERTICES_MIN,
                        DeclarativeMeshRecipe.MAX_MAX_VERTICES,
                        MAX_VERTICES_STEP,
                        DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES),
                new AlgorithmParameterDescriptor.TextParameter(
                        PARAMETER_RECIPE_JSON,
                        localization.text(labelKey(PARAMETER_RECIPE_JSON)),
                        localization.text(descriptionKey(PARAMETER_RECIPE_JSON)),
                        RECIPE_JSON_MAX_LENGTH,
                        ""));
    }

    private static List<AlgorithmPreset> presets(final PluginLocalization localization) {
        final String defaultMargin =
                AlgorithmParameters.canonicalDecimal(DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX);
        final LinkedHashMap<String, String> autoValues = new LinkedHashMap<>();
        autoValues.put(PARAMETER_TOPOLOGY, TOPOLOGY_AUTO);
        autoValues.put(PARAMETER_OUTER_MARGIN_PX, defaultMargin);
        autoValues.put(PARAMETER_ALPHA_THRESHOLD, Integer.toString(DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD));

        final LinkedHashMap<String, String> radialValues = new LinkedHashMap<>();
        radialValues.put(PARAMETER_TOPOLOGY, TopologyPrimitive.CONCENTRIC_RADIAL.wireName());
        radialValues.put(PARAMETER_OUTER_MARGIN_PX, defaultMargin);
        radialValues.put(PARAMETER_RADIAL_RINGS, Integer.toString(RADIAL_RINGS_DEFAULT));

        final LinkedHashMap<String, String> stripValues = new LinkedHashMap<>();
        stripValues.put(PARAMETER_TOPOLOGY, TopologyPrimitive.MEDIAL_AXIS_STRIP.wireName());
        stripValues.put(PARAMETER_OUTER_MARGIN_PX, defaultMargin);
        stripValues.put(PARAMETER_STRIP_LENGTH_SEGMENTS, Integer.toString(MedialAxisStripSpec.DEFAULT_LENGTH_SEGMENTS));
        stripValues.put(PARAMETER_STRIP_CROSS_COLUMNS, Integer.toString(STRIP_CROSS_DEFAULT));

        final LinkedHashMap<String, String> clothValues = new LinkedHashMap<>();
        clothValues.put(PARAMETER_TOPOLOGY, TopologyPrimitive.CONTOUR_OFFSET_GRID.wireName());
        clothValues.put(PARAMETER_OUTER_MARGIN_PX, defaultMargin);
        clothValues.put(PARAMETER_GRID_INSET_RINGS, Integer.toString(ContourOffsetGridSpec.DEFAULT_INSET_RINGS));
        clothValues.put(
                PARAMETER_GRID_RELAXATION, Integer.toString(ContourOffsetGridSpec.DEFAULT_RELAXATION_ITERATIONS));

        return List.of(
                new AlgorithmPreset(localization.text(PRESET_AUTO_KEY), autoValues),
                new AlgorithmPreset(localization.text(PRESET_RADIAL_KEY), radialValues),
                new AlgorithmPreset(localization.text(PRESET_STRIP_KEY), stripValues),
                new AlgorithmPreset(localization.text(PRESET_CLOTH_KEY), clothValues));
    }

    /** Generates evenly distributed strictly increasing radial ring ratios for the requested count. */
    static List<Double> buildRadialRingRatios(final int ringCount) {
        if (ringCount <= 1) {
            return List.of(RADIAL_RING_SINGLE);
        }
        final List<Double> ratios = new ArrayList<>(ringCount);
        for (int i = 0; i < ringCount; i++) {
            final double raw = RADIAL_RING_START + (RADIAL_RING_END - RADIAL_RING_START) * i / (ringCount - 1);
            ratios.add(Math.rint(raw * RATIO_ROUND_SCALE) / RATIO_ROUND_SCALE);
        }
        return Collections.unmodifiableList(ratios);
    }

    /** Generates symmetric strictly ascending cross-sectional strip ratios spanning {@code [-1, 1]}. */
    static List<Double> buildSymmetricCrossRatios(final int columnCount) {
        final List<Double> ratios = new ArrayList<>(columnCount);
        for (int i = 0; i < columnCount; i++) {
            if (i == 0) {
                ratios.add(-1.0);
            } else if (i == columnCount - 1) {
                ratios.add(1.0);
            } else {
                final double raw = -1.0 + 2.0 * i / (columnCount - 1);
                ratios.add(Math.rint(raw * RATIO_ROUND_SCALE) / RATIO_ROUND_SCALE);
            }
        }
        return Collections.unmodifiableList(ratios);
    }

    private static DeclarativeMeshRecipe buildRecipe(
            final TopologyPrimitive primitive, final AlgorithmParameters values, final AutoMeshRequest request) {
        final double outerMarginPx = values.decimal(PARAMETER_OUTER_MARGIN_PX);
        final int alphaThreshold = values.integer(PARAMETER_ALPHA_THRESHOLD);
        final int configuredMax = values.integer(PARAMETER_MAX_VERTICES);
        final int maxVertices = request.hasVertexTarget()
                ? Math.max(DeclarativeMeshRecipe.MIN_MAX_VERTICES, Math.min(configuredMax, request.vertexTarget()))
                : configuredMax;
        final ConcentricRadialSpec radialSpec = primitive == TopologyPrimitive.CONCENTRIC_RADIAL
                ? new ConcentricRadialSpec(
                        null,
                        buildRadialRingRatios(values.integer(PARAMETER_RADIAL_RINGS)),
                        ConcentricRadialSpec.DEFAULT_RAY_SAMPLES,
                        ConcentricRadialSpec.DEFAULT_PEAK_PROMINENCE,
                        ConcentricRadialSpec.DEFAULT_MIN_PEAK_SEPARATION_DEG,
                        ConcentricRadialSpec.DEFAULT_ANGULAR_SEGMENTS,
                        ConcentricRadialSpec.DEFAULT_FLANK_TOLERANCE_PX,
                        true)
                : null;
        final MedialAxisStripSpec stripSpec = primitive == TopologyPrimitive.MEDIAL_AXIS_STRIP
                ? new MedialAxisStripSpec(
                        values.integer(PARAMETER_STRIP_LENGTH_SEGMENTS),
                        buildSymmetricCrossRatios(values.integer(PARAMETER_STRIP_CROSS_COLUMNS)),
                        MedialAxisStripSpec.DEFAULT_SMOOTHING_PASSES,
                        MedialAxisStripSpec.DEFAULT_END_CAP_MARGIN_PX)
                : null;
        final ContourOffsetGridSpec gridSpec = primitive == TopologyPrimitive.CONTOUR_OFFSET_GRID
                ? new ContourOffsetGridSpec(
                        null,
                        null,
                        values.integer(PARAMETER_GRID_INSET_RINGS),
                        values.integer(PARAMETER_GRID_RELAXATION),
                        ContourOffsetGridSpec.DEFAULT_SIMPLIFY_TOLERANCE_PX)
                : null;
        final FeatureAnchoredPatchSpec patchSpec = primitive == TopologyPrimitive.FEATURE_ANCHORED_PATCH
                ? new FeatureAnchoredPatchSpec(
                        new ContourOffsetGridSpec(
                                null,
                                null,
                                values.integer(PARAMETER_GRID_INSET_RINGS),
                                values.integer(PARAMETER_GRID_RELAXATION),
                                ContourOffsetGridSpec.DEFAULT_SIMPLIFY_TOLERANCE_PX),
                        List.of(),
                        List.of())
                : null;
        return new DeclarativeMeshRecipe(
                DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                primitive,
                outerMarginPx,
                alphaThreshold,
                maxVertices,
                radialSpec,
                stripSpec,
                gridSpec,
                patchSpec);
    }

    /** Compute implementation executing four-frame deterministic semantic placement. */
    private static final class SemanticCompute implements AutoMeshCompute {

        private final PluginLocalization localization;
        private final List<AlgorithmParameterDescriptor> parameters;

        SemanticCompute(final PluginLocalization localization, final List<AlgorithmParameterDescriptor> parameters) {
            this.localization = localization;
            this.parameters = parameters;
        }

        @Override
        public AutoMeshResult compute(final AutoMeshRequest request, final CancellationToken cancellation) {
            if (cancellation.isCancellationRequested()) {
                return AutoMeshResult.Cancelled.INSTANCE;
            }
            final TexturePixels texture = request.texture().orElse(null);
            if (texture == null) {
                return new AutoMeshResult.Rejected(REASON_NO_TEXTURE, localization.text(NO_TEXTURE_KEY));
            }
            try {
                final AlgorithmParameters values = AlgorithmParameters.of(parameters, request.parameterValues());
                final String recipeJson = values.text(PARAMETER_RECIPE_JSON);
                final SolveResult solved;
                if (!recipeJson.isBlank()) {
                    final DeclarativeMeshRecipe parsed = DeclarativeMeshRecipe.parseJson(recipeJson);
                    solved = DeclarativeMeshEngine.solve(request.geometry(), texture, parsed);
                } else {
                    final String selectedTopology = values.option(PARAMETER_TOPOLOGY);
                    if (TOPOLOGY_AUTO.equals(selectedTopology)) {
                        final double outerMargin = values.decimal(PARAMETER_OUTER_MARGIN_PX);
                        final int alphaThreshold = values.integer(PARAMETER_ALPHA_THRESHOLD);
                        final int padding =
                                Math.max(MIN_SOLVE_PADDING_PX, (int) Math.ceil(outerMargin) + MARGIN_PADDING_SLACK_PX);
                        final CroppedAlphaContext context =
                                CoordinateFrames.extract(request.geometry(), texture, alphaThreshold, padding);
                        final SilhouetteAnalyzer.SilhouetteSummary silhouette = SilhouetteAnalyzer.analyze(context);
                        final DeclarativeMeshRecipe recipe =
                                buildRecipe(silhouette.recommendedRecipe().topology(), values, request);
                        solved = DeclarativeMeshEngine.solveCropped(context, recipe);
                    } else {
                        final TopologyPrimitive primitive = TopologyPrimitive.fromWireName(selectedTopology);
                        final DeclarativeMeshRecipe recipe = buildRecipe(primitive, values, request);
                        solved = DeclarativeMeshEngine.solve(request.geometry(), texture, recipe);
                    }
                }
                if (cancellation.isCancellationRequested()) {
                    return AutoMeshResult.Cancelled.INSTANCE;
                }
                if (!solved.isWritable()) {
                    final String details =
                            String.join(VIOLATION_DELIMITER, solved.quality().violations());
                    return new AutoMeshResult.Rejected(
                            REASON_QUALITY_GATE, RejectionText.of(localization.text(QUALITY_GATE_KEY), details));
                }
                return new AutoMeshResult.Success(solved.geometry(), formatSummary(solved));
            } catch (CancellationException cancelled) {
                return AutoMeshResult.Cancelled.INSTANCE;
            } catch (IllegalArgumentException | IllegalStateException failure) {
                final String detail = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                return new AutoMeshResult.Rejected(
                        REASON_PLANNING_FAILED, RejectionText.of(localization.text(PLANNING_FAILED_KEY), detail));
            }
        }

        private static String formatSummary(final SolveResult solved) {
            final QualityReport quality = solved.quality();
            return "topology=" + solved.recipe().topology().wireName()
                    + ", vertices=" + quality.vertexCount()
                    + ", triangles=" + quality.triangleCount()
                    + ", boundaryEdges=" + quality.outerBoundaryEdgeCount()
                    + ", minAngleDeg=" + String.format(Locale.ROOT, "%.1f", quality.minInteriorAngleDeg())
                    + ", coverage=" + String.format(Locale.ROOT, "%.4f", quality.opaqueCoverageRatio());
        }
    }
}
