package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.geometry.McpGeometryQuality;
import dev.turboism.plugin.mcp.geometry.McpKeyformContinuity;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.McpUvAlphaCoverage;
import dev.turboism.plugin.mcp.geometry.McpWarpQuality;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** Unified read-only geometry, warp-fold, and keyform-continuity validator across live model objects. */
public final class McpValidationDomain {

    /** Cross-package constant or field for check. */
    public static final String CHECK = "turboism.validation.check";

    private static final String CHECK_GEOMETRY = "geometry";
    private static final String CHECK_WARP = "warp";
    private static final String CHECK_CONTINUITY = "continuity";
    private static final String CHECK_CONTAINMENT = "containment";
    private static final String CHECK_TEXTURE_COVERAGE = "texture_coverage";
    private static final List<String> ALL_CHECKS =
            List.of(CHECK_GEOMETRY, CHECK_WARP, CHECK_CONTINUITY, CHECK_CONTAINMENT, CHECK_TEXTURE_COVERAGE);
    private static final List<String> KINDS = List.of("art_mesh", "warp_deformer", "rotation_deformer");
    private static final int MAX_OBJECTS = 64;
    private static final int MAX_FORMS_PER_OBJECT = 32;
    private static final int DEFAULT_MAX_FINDINGS = 24;
    private static final int MAX_FINDINGS_LIMIT = 200;
    private static final int MAX_RESPONSE_BYTES = 240 * 1024;
    private static final double DEFAULT_MIN_JACOBIAN = 0.05;
    private static final double DEFAULT_MIN_AREA_RATIO = 0.05;
    private static final double DEFAULT_MAX_EDGE_STRETCH = 4.0;
    private static final double DEFAULT_MIN_EDGE_COMPRESSION = 0.25;
    private static final double DEFAULT_MAX_ASPECT_RATIO = 20.0;
    private static final double DEFAULT_MAX_POS_SLOPE = 250.0;
    private static final double DEFAULT_MAX_ANGLE_SLOPE = 90.0;
    private static final double DEFAULT_MAX_SCALE_SLOPE = 2.0;

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpValidationDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpValidationDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "model_validation",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Direct geometry, warp Jacobian, and keyform continuity checks on active model objects."))),
                execution,
                this::check)));
    }

    private Map<String, Object> check(final Map<String, Object> args) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final CubismModel model = active.model();
            final String kind =
                    args.containsKey("kind") ? McpDomainSupport.text(args.get("kind"), 32) : "warp_deformer";
            if (!KINDS.contains(kind)) {
                throw new IllegalArgumentException("kind must be art_mesh, warp_deformer, or rotation_deformer");
            }
            final Set<String> checks = parseChecks(args.get("checks"), kind);
            final McpUvAlphaCoverage.Thresholds uvThresholds =
                    McpUvAlphaCoverage.Thresholds.parse(args.get("textureCoverageThresholds"));
            final int maxFindings = args.containsKey("maxFindings")
                    ? Math.max(1, Math.min(MAX_FINDINGS_LIMIT, ((Number) args.get("maxFindings")).intValue()))
                    : DEFAULT_MAX_FINDINGS;
            final List<String> objectIds = resolveObjectIds(model, kind, args);
            final McpTexturePixelBatch pixelBatch = "art_mesh".equals(kind) && checks.contains(CHECK_TEXTURE_COVERAGE)
                    ? new McpTexturePixelBatch(model)
                    : null;
            final long[] remainingPixelTestBudget = {McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET};

            final List<Map<String, Object>> results = new ArrayList<>();
            int totalFindings = 0;
            boolean anyIncomplete = false;
            for (String objectId : objectIds) {
                final Map<String, Object> row = validateOne(
                        model, kind, objectId, checks, maxFindings, pixelBatch, uvThresholds, remainingPixelTestBudget);
                totalFindings += ((Number) row.get("findingCount")).intValue();
                if ("INCOMPLETE".equals(row.get("verdict"))) {
                    anyIncomplete = true;
                }
                results.add(row);
            }
            final String verdict = anyIncomplete ? "INCOMPLETE" : totalFindings == 0 ? "PASS" : "FINDINGS";
            final Map<String, Object> response = linked(
                    entry("ok", true),
                    entry("state", active.binding()),
                    entry("kind", kind),
                    entry("checks", List.copyOf(checks)),
                    entry("checkedCount", results.size()),
                    entry("totalFindings", totalFindings),
                    entry("verdict", verdict),
                    entry("results", List.copyOf(results)));
            if (McpDomainSupport.bytes(response) > MAX_RESPONSE_BYTES) {
                return envelope(linked(
                        entry("ok", false),
                        entry("error", "BUDGET_EXCEEDED"),
                        entry("message", "Validation response exceeded 240 KiB byte budget")));
            }
            return envelope(response);
        } catch (RuntimeException failure) {
            final String code = failure instanceof McpStoredAuthoringDomain.NoModel
                    ? "NO_ACTIVE_MODEL"
                    : failure instanceof NoSuchElementException
                            ? "NOT_FOUND"
                            : failure instanceof IllegalArgumentException ? "INVALID_ARGUMENT" : "VALIDATION_FAILED";
            return envelope(linked(
                    entry("ok", false),
                    entry("error", code),
                    entry("message", failure.getMessage() == null ? code : failure.getMessage())));
        }
    }

    private static Map<String, Object> validateOne(
            final CubismModel model,
            final String kind,
            final String objectId,
            final Set<String> checks,
            final int maxFindings,
            final McpTexturePixelBatch pixelBatch,
            final McpUvAlphaCoverage.Thresholds uvThresholds,
            final long[] remainingPixelTestBudget) {
        final List<Map<String, Object>> findings = new ArrayList<>();
        long findingCount = 0;
        String error = null;
        McpUvAlphaCoverage.Report coverageReport = null;
        try {
            if ("warp_deformer".equals(kind)) {
                final Deformer deformer = model.deformers().find(new DeformerId(objectId));
                if (!(deformer instanceof WarpDeformer warp)) {
                    throw new IllegalArgumentException("Not a WarpDeformer: " + objectId);
                }
                final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
                if (checks.contains(CHECK_WARP) && !snap.axes().isEmpty()) {
                    final String defaultGuid = defaultWarpFormGuid(snap);
                    final List<String> targets = snap.forms().stream()
                            .map(WarpAuthoringSnapshot.Form::formGuid)
                            .filter(g -> !g.equals(defaultGuid))
                            .limit(MAX_FORMS_PER_OBJECT)
                            .toList();
                    if (defaultGuid != null && !targets.isEmpty()) {
                        final var report =
                                McpWarpQuality.analyze(snap, defaultGuid, targets, DEFAULT_MIN_JACOBIAN, maxFindings);
                        findingCount += report.findingCount();
                        appendFindings(findings, CHECK_WARP, report.findings(), maxFindings);
                    }
                }
                if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                    final var report = McpKeyformContinuity.analyze(
                            snap,
                            new McpKeyformContinuity.Thresholds(
                                    DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                            maxFindings);
                    findingCount += report.findingCount();
                    appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                }
                if (checks.contains(CHECK_CONTAINMENT)) {
                    final var containment = warp.validateContainment();
                    final var containmentFindings = McpWarpQuality.projectContainmentFindings(containment);
                    findingCount += containmentFindings.size();
                    appendFindings(findings, CHECK_CONTAINMENT, containmentFindings, maxFindings);
                }
            } else if ("art_mesh".equals(kind)) {
                final Drawable drawable = model.drawables().find(new ArtMeshId(objectId));
                final ArtMeshAuthoringSnapshot snap = drawable.authoringSnapshot();
                if (checks.contains(CHECK_GEOMETRY)) {
                    final var thresholds = new McpGeometryQuality.Thresholds(
                            DEFAULT_MIN_AREA_RATIO,
                            DEFAULT_MAX_EDGE_STRETCH,
                            DEFAULT_MIN_EDGE_COMPRESSION,
                            DEFAULT_MAX_ASPECT_RATIO);
                    final var report = McpGeometryQuality.analyze(snap, true, null, List.of(), thresholds, maxFindings);
                    findingCount += report.findingCount();
                    appendFindings(findings, CHECK_GEOMETRY, report.findings(), maxFindings);
                }
                if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                    final var report = McpKeyformContinuity.analyze(
                            snap,
                            new McpKeyformContinuity.Thresholds(
                                    DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                            maxFindings);
                    findingCount += report.findingCount();
                    appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                }
                if (checks.contains(CHECK_TEXTURE_COVERAGE)) {
                    final McpTexturePixelBatch.TextureSample sample = pixelBatch.sampleOf(drawable);
                    final int remainingFindings = Math.max(0, maxFindings - findings.size());
                    coverageReport = McpUvAlphaCoverage.analyze(
                            snap.sourceGeometry(),
                            sample.pixels(),
                            sample.textureInput(),
                            uvThresholds,
                            remainingFindings,
                            remainingPixelTestBudget[0]);
                    remainingPixelTestBudget[0] =
                            Math.max(0L, remainingPixelTestBudget[0] - coverageReport.pixelCellsTested());
                    findingCount += coverageReport.findingCount();
                    appendFindings(findings, CHECK_TEXTURE_COVERAGE, coverageReport.findings(), maxFindings);
                }
            } else {
                final Deformer deformer = model.deformers().find(new DeformerId(objectId));
                if (!(deformer instanceof RotationDeformer rotation)) {
                    throw new IllegalArgumentException("Not a RotationDeformer: " + objectId);
                }
                final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
                if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                    final var report = McpKeyformContinuity.analyze(
                            snap,
                            new McpKeyformContinuity.Thresholds(
                                    DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                            maxFindings);
                    findingCount += report.findingCount();
                    appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                }
            }
        } catch (RuntimeException failure) {
            error = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        }
        final String verdict = error != null
                ? "SKIPPED"
                : coverageReport != null && coverageReport.budgetExceeded()
                        ? "INCOMPLETE"
                        : findingCount == 0 ? "PASS" : "FINDINGS";
        final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
        row.put("objectId", objectId);
        row.put("findingCount", findingCount);
        row.put("verdict", verdict);
        row.put("error", error);
        row.put("findings", List.copyOf(findings));
        if (coverageReport != null) {
            row.put("textureCoverage", coverageReport.toSummaryMap());
        }
        return row;
    }

    private static void appendFindings(
            final List<Map<String, Object>> target,
            final String category,
            final List<Map<String, Object>> source,
            final int maxFindings) {
        for (Map<String, Object> item : source) {
            if (target.size() >= maxFindings) break;
            final LinkedHashMap<String, Object> enriched = new LinkedHashMap<>(item);
            enriched.put("category", category);
            target.add(enriched);
        }
    }

    private static String defaultWarpFormGuid(final WarpAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(axis -> defaults.put(axis.parameterGuid(), axis.defaultValue()));
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Float.compare(c.value(), defaults.get(c.parameterGuid())) == 0)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    private static Set<String> parseChecks(final Object raw, final String kind) {
        if (raw == null) {
            return switch (kind) {
                case "warp_deformer" -> new LinkedHashSet<>(List.of(CHECK_WARP, CHECK_CONTINUITY));
                case "art_mesh" -> new LinkedHashSet<>(List.of(CHECK_GEOMETRY, CHECK_CONTINUITY));
                default -> new LinkedHashSet<>(List.of(CHECK_CONTINUITY));
            };
        }
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("checks must be a non-empty list");
        }
        final Set<String> result = new LinkedHashSet<>();
        for (Object item : list) {
            final String value = McpDomainSupport.text(item, 32);
            if (!ALL_CHECKS.contains(value)) {
                throw new IllegalArgumentException("Unsupported check: " + value);
            }
            result.add(value);
        }
        return result;
    }

    private static List<String> resolveObjectIds(
            final CubismModel model, final String kind, final Map<String, Object> args) {
        if (args.containsKey("objectIds")) {
            if (!(args.get("objectIds") instanceof List<?> raw) || raw.isEmpty() || raw.size() > MAX_OBJECTS) {
                throw new IllegalArgumentException("objectIds must contain 1.." + MAX_OBJECTS + " IDs");
            }
            return raw.stream()
                    .map(v -> McpDomainSupport.text(v, 256))
                    .distinct()
                    .toList();
        }
        if (Boolean.TRUE.equals(args.get("all"))) {
            return switch (kind) {
                case "warp_deformer" ->
                    model.warpDeformers().all().stream()
                            .map(w -> w.id().value())
                            .limit(MAX_OBJECTS)
                            .toList();
                case "rotation_deformer" ->
                    model.rotationDeformers().all().stream()
                            .map(r -> r.id().value())
                            .limit(MAX_OBJECTS)
                            .toList();
                default ->
                    model.drawables().all().stream()
                            .map(d -> d.id().value())
                            .limit(MAX_OBJECTS)
                            .toList();
            };
        }
        throw new IllegalArgumentException("Specify objectIds or all=true");
    }

    private static Map<String, Object> definition() {
        return linked(
                entry("name", CHECK),
                entry("title", "Validate model geometry, warp folds, keyform continuity, and UV alpha coverage"),
                entry(
                        "description",
                        "Runs direct warp Jacobian fold checks, ArtMesh topology/overlap checks, bounded UV alpha texture coverage diagnostics (sharing texture reads per authored resource), and keyform slope continuity checks across up to 64 active model objects without requiring prior snapshot tokens."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("kind", enumSchema(KINDS)),
                                        entry("objectIds", nonEmptyBoundedArray(text(256), MAX_OBJECTS)),
                                        entry("all", booleanSchema()),
                                        entry(
                                                "checks",
                                                nonEmptyBoundedArray(enumSchema(ALL_CHECKS), ALL_CHECKS.size())),
                                        entry("textureCoverageThresholds", McpUvAlphaCoverage.thresholdsSchema()),
                                        entry(
                                                "maxFindings",
                                                Map.of(
                                                        "type",
                                                        "integer",
                                                        "minimum",
                                                        1,
                                                        "maximum",
                                                        MAX_FINDINGS_LIMIT))),
                                List.of())),
                entry(
                        "outputSchema",
                        oneOf(
                                object(
                                        properties(
                                                entry("ok", constant(true)),
                                                entry("state", McpDocumentFileSchemas.state()),
                                                entry("kind", enumSchema(KINDS)),
                                                entry("checks", array(enumSchema(ALL_CHECKS))),
                                                entry("checkedCount", nonNegativeInteger()),
                                                entry("totalFindings", nonNegativeInteger()),
                                                entry("verdict", enumSchema(List.of("PASS", "FINDINGS", "INCOMPLETE"))),
                                                entry("results", array(validationResultSchema()))),
                                        List.of(
                                                "ok",
                                                "state",
                                                "kind",
                                                "checks",
                                                "checkedCount",
                                                "totalFindings",
                                                "verdict",
                                                "results")),
                                object(properties(
                                        entry("ok", constant(false)),
                                        entry("error", text(128)),
                                        entry("message", stringSchema()))))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> validationResultSchema() {
        final Map<String, Object> warpFinding = object(properties(
                entry("category", constant(CHECK_WARP)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", stringSchema()),
                entry("row", nonNegativeInteger()),
                entry("column", nonNegativeInteger()),
                entry("controlPointIndices", array(nonNegativeInteger())),
                entry("observedMinimumAbsJacobianRatio", numberSchema()),
                entry("threshold", numberSchema())));
        final Map<String, Object> geometryFinding = object(properties(
                entry("category", constant(CHECK_GEOMETRY)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", nullable(stringSchema())),
                entry("triangleIndex", nullable(nonNegativeInteger())),
                entry("relatedTriangleIndex", nullable(nonNegativeInteger())),
                entry("indices", array(nonNegativeInteger())),
                entry("observed", nullable(numberSchema())),
                entry("threshold", nullable(numberSchema()))));
        final Map<String, Object> continuityFinding = object(properties(
                entry("category", constant(CHECK_CONTINUITY)),
                entry("parameterGuid", stringSchema()),
                entry(
                        "centerCoordinates",
                        array(object(
                                properties(entry("parameterGuid", stringSchema()), entry("value", numberSchema()))))),
                entry("formGuids", array(stringSchema())),
                entry("axisValues", array(numberSchema())),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("component", stringSchema()),
                entry("pointIndex", nullable(nonNegativeInteger())),
                entry("observed", numberSchema()),
                entry("threshold", numberSchema())));
        final Map<String, Object> containmentFinding = object(properties(
                entry("category", constant(CHECK_CONTAINMENT)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("parentDeformerId", stringSchema()),
                entry("childId", stringSchema()),
                entry("childKind", stringSchema()),
                entry("vertexIndex", nonNegativeInteger()),
                entry("evaluatedPosition", object(properties(entry("x", numberSchema()), entry("y", numberSchema())))),
                entry("distanceOutside", numberSchema())));
        final Map<String, Object> textureCoverageFinding = object(properties(
                entry("category", constant(CHECK_TEXTURE_COVERAGE)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", nullable(stringSchema())),
                entry("triangleIndex", nullable(nonNegativeInteger())),
                entry("relatedTriangleIndex", nullable(nonNegativeInteger())),
                entry("indices", array(nonNegativeInteger())),
                entry("observed", nullable(numberSchema())),
                entry("threshold", nullable(numberSchema()))));
        return object(
                properties(
                        entry("objectId", stringSchema()),
                        entry("findingCount", nonNegativeInteger()),
                        entry("verdict", enumSchema(List.of("PASS", "FINDINGS", "INCOMPLETE", "SKIPPED"))),
                        entry("error", nullable(stringSchema())),
                        entry(
                                "findings",
                                array(oneOf(
                                        warpFinding,
                                        geometryFinding,
                                        continuityFinding,
                                        containmentFinding,
                                        textureCoverageFinding))),
                        entry("textureCoverage", McpUvAlphaCoverage.summarySchema())),
                List.of("objectId", "findingCount", "verdict", "error", "findings"));
    }
}
