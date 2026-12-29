package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Shared synchronous pre-commit incremental geometry safety gate for MCP model write paths.
 *
 * <p>Compares affected target ArtMeshes (including meshes beneath edited WarpDeformers and
 * RotationDeformers) between a pre-mutation baseline snapshot and a post-mutation candidate
 * snapshot across bounded affected parameter coordinates. Preexisting geometry defects are counted
 * in {@code preexisting*} fields without blocking valid edits; only newly introduced non-finite
 * coordinates, invalid topology, flipped triangles, zero-area degeneracies, or area collapses
 * trigger rejection.</p>
 */
public final class McpPreCommitGeometryGate {

    /** Error code returned when a write is rejected by the pre-commit geometry gate. */
    public static final String ERROR_CODE = "GEOMETRY_SAFETY_REJECTED";

    /** Warning code emitted when target count or coordinate Cartesian product exceeds sampling caps. */
    public static final String WARNING_SAMPLING_LIMIT = "GEOMETRY_SAMPLING_LIMIT";

    /** Warning code emitted when preexisting baseline defects were observed on affected targets. */
    public static final String WARNING_PREEXISTING_DEFECTS = "GEOMETRY_PREEXISTING_DEFECTS";

    /** Warning code emitted when {@link Policy#WARN_ONLY} allowed a write with new violations through. */
    public static final String WARNING_WARN_ONLY_BYPASS = "GEOMETRY_SAFETY_WARN_ONLY";

    /** Default maximum affected ArtMeshes evaluated per commit. */
    public static final int DEFAULT_MAX_TARGETS = 128;

    /** Default maximum parameter coordinate poses evaluated per commit. */
    public static final int DEFAULT_MAX_COORDINATE_SAMPLES = 64;

    /** Default maximum detailed violation entries retained in {@link SafetyReport}. */
    public static final int DEFAULT_MAX_VIOLATIONS = 64;

    /** Default maximum triangle indices retained per violation entry. */
    public static final int DEFAULT_MAX_TRIANGLES_PER_VIOLATION = 32;

    /** Maximum serialized UTF-8 byte budget for a {@link SafetyReport} map payload. */
    public static final int MAX_REPORT_BYTES = 64 * 1024;

    private static final int SUMMARY_MAX_TARGETS = 16;
    private static final int SUMMARY_MAX_COORDINATES = 8;
    private static final int SUMMARY_MAX_VIOLATIONS = 8;
    private static final int SUMMARY_MAX_WARNINGS = 8;

    private final McpEvaluatedMeshQuality.Thresholds thresholds;
    private final int maxTargets;
    private final int maxCoordinateSamples;
    private final int maxViolations;
    private final int maxTrianglesPerViolation;

    /** Creates a gate with default quality thresholds and sampling budgets. */
    public McpPreCommitGeometryGate() {
        this(
                McpEvaluatedMeshQuality.Thresholds.defaults(),
                DEFAULT_MAX_TARGETS,
                DEFAULT_MAX_COORDINATE_SAMPLES,
                DEFAULT_MAX_VIOLATIONS,
                DEFAULT_MAX_TRIANGLES_PER_VIOLATION);
    }

    /**
     * Creates a gate with explicit quality thresholds and sampling budgets.
     *
     * @param thresholds evaluated mesh quality thresholds
     * @param maxTargets maximum affected ArtMeshes evaluated per commit ({@code >= 1})
     * @param maxCoordinateSamples maximum parameter coordinate poses evaluated per commit ({@code >= 1})
     * @param maxViolations maximum violation records retained ({@code >= 1})
     * @param maxTrianglesPerViolation maximum triangle indices retained per violation ({@code >= 1})
     */
    public McpPreCommitGeometryGate(
            final McpEvaluatedMeshQuality.Thresholds thresholds,
            final int maxTargets,
            final int maxCoordinateSamples,
            final int maxViolations,
            final int maxTrianglesPerViolation) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        if (maxTargets < 1 || maxCoordinateSamples < 1 || maxViolations < 1 || maxTrianglesPerViolation < 1) {
            throw new IllegalArgumentException("Geometry gate budgets must be positive");
        }
        this.maxTargets = maxTargets;
        this.maxCoordinateSamples = maxCoordinateSamples;
        this.maxViolations = maxViolations;
        this.maxTrianglesPerViolation = maxTrianglesPerViolation;
    }

    /** Enforcement policy for the pre-commit geometry gate. */
    public enum Policy {
        /** Reject and roll back the write when any new geometry violation is detected (default). */
        ENFORCE("enforce"),
        /** Allow the write to commit while retaining the full diagnostic {@link SafetyReport}. */
        WARN_ONLY("warn_only");

        private final String wireValue;

        Policy(final String wireValue) {
            this.wireValue = wireValue;
        }

        /**
         * Returns the JSON wire string for this policy.
         *
         * @return {@code "enforce"} or {@code "warn_only"}
         */
        public String wireValue() {
            return wireValue;
        }

        /**
         * Parses an optional {@code geometrySafety} argument value, defaulting to {@link #ENFORCE}.
         *
         * @param raw raw argument value (may be {@code null})
         * @return parsed {@link Policy}
         * @throws IllegalArgumentException if {@code raw} is not {@code null}, {@code "enforce"}, or {@code "warn_only"}
         */
        public static Policy parse(final Object raw) {
            if (raw == null) {
                return ENFORCE;
            }
            if (raw instanceof String text) {
                if ("enforce".equals(text)) {
                    return ENFORCE;
                }
                if ("warn_only".equals(text)) {
                    return WARN_ONLY;
                }
            }
            throw new IllegalArgumentException("geometrySafety must be 'enforce' or 'warn_only'");
        }
    }

    /** Structured reason code for a newly introduced geometry safety violation. */
    public enum Reason {
        /** Newly introduced {@code NaN} or infinite vertex coordinates. */
        GEOMETRY_NON_FINITE,
        /** Newly introduced invalid vertex buffer or triangle index topology. */
        GEOMETRY_INVALID_TOPOLOGY,
        /** Newly introduced winding-inverted triangle relative to rest pose. */
        GEOMETRY_NEW_FLIP,
        /** Newly introduced zero-area degenerate triangle ({@code |2*area| <= MIN_AREA_EPSILON}). */
        GEOMETRY_NEW_DEGENERATE,
        /** Newly introduced area-collapsed triangle below the configured area-ratio threshold. */
        GEOMETRY_NEW_COLLAPSE
    }

    /**
     * Explicit incremental scope extracted from a write request before snapshot diffing.
     *
     * @param artMeshIds directly targeted ArtMesh IDs
     * @param deformerIds directly targeted WarpDeformer / RotationDeformer IDs
     * @param glueIds directly targeted Glue IDs
     * @param explicitCoordinates explicit parameter coordinate poses touched by the write
     * @param touchedParameterIds parameter IDs or GUIDs referenced by the write
     * @param fullScan whether to evaluate all model ArtMeshes instead of scoping
     */
    public record Scope(
            Set<String> artMeshIds,
            Set<String> deformerIds,
            Set<String> glueIds,
            List<Map<String, Float>> explicitCoordinates,
            Set<String> touchedParameterIds,
            boolean fullScan) {

        /**
         * Creates an immutable scope record.
         *
         * @param artMeshIds directly targeted ArtMesh IDs
         * @param deformerIds directly targeted deformer IDs
         * @param glueIds directly targeted glue IDs
         * @param explicitCoordinates explicit parameter coordinate poses
         * @param touchedParameterIds referenced parameter IDs or GUIDs
         * @param fullScan whether to evaluate all model ArtMeshes
         */
        public Scope {
            artMeshIds = artMeshIds == null ? Set.of() : Set.copyOf(artMeshIds);
            deformerIds = deformerIds == null ? Set.of() : Set.copyOf(deformerIds);
            glueIds = glueIds == null ? Set.of() : Set.copyOf(glueIds);
            explicitCoordinates = explicitCoordinates == null ? List.of() : List.copyOf(explicitCoordinates);
            touchedParameterIds = touchedParameterIds == null ? Set.of() : Set.copyOf(touchedParameterIds);
        }

        /**
         * Returns an empty scope with no explicit targets or coordinates.
         *
         * @return empty scope
         */
        public static Scope empty() {
            return new Scope(Set.of(), Set.of(), Set.of(), List.of(), Set.of(), false);
        }
    }

    /**
     * One structured geometry safety violation entry.
     *
     * @param reason violation reason code
     * @param targetId affected ArtMesh ID
     * @param targetName affected ArtMesh display name
     * @param coordinates evaluated parameter coordinates where the violation occurred
     * @param triangleIndices bounded list of offending 0-based triangle indices (empty for non-triangle issues)
     * @param count number of newly introduced defects for this entry
     * @param baselineCount defect count in the pre-mutation baseline
     * @param candidateCount defect count in the post-mutation candidate
     * @param message human-readable diagnostic summary
     */
    public record Violation(
            Reason reason,
            String targetId,
            String targetName,
            Map<String, Float> coordinates,
            List<Integer> triangleIndices,
            int count,
            int baselineCount,
            int candidateCount,
            String message) {

        /**
         * Creates an immutable violation entry.
         *
         * @param reason violation reason code
         * @param targetId affected ArtMesh ID
         * @param targetName affected ArtMesh display name
         * @param coordinates evaluated parameter coordinates
         * @param triangleIndices bounded list of offending triangle indices
         * @param count newly introduced defect count
         * @param baselineCount baseline defect count
         * @param candidateCount candidate defect count
         * @param message human-readable diagnostic summary
         */
        public Violation {
            reason = Objects.requireNonNull(reason, "reason");
            targetId = Objects.requireNonNull(targetId, "targetId");
            targetName = targetName == null ? targetId : targetName;
            coordinates =
                    coordinates == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(coordinates));
            triangleIndices = triangleIndices == null ? List.of() : List.copyOf(triangleIndices);
            message = message == null ? reason.name() : message;
        }

        /**
         * Converts this violation to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("reason", reason.name());
            out.put("targetId", targetId);
            out.put("targetName", targetName);
            out.put("coordinates", coordinateList(coordinates));
            out.put("triangleIndices", triangleIndices);
            out.put("count", count);
            out.put("baselineCount", baselineCount);
            out.put("candidateCount", candidateCount);
            out.put("message", message);
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Non-blocking warning recorded during pre-commit geometry evaluation.
     *
     * @param code warning code (e.g. {@link #WARNING_SAMPLING_LIMIT})
     * @param message human-readable warning explanation
     * @param details optional structured metadata
     */
    public record Warning(String code, String message, Map<String, Object> details) {

        /**
         * Creates an immutable warning record.
         *
         * @param code warning code
         * @param message warning explanation
         * @param details optional structured metadata
         */
        public Warning {
            code = Objects.requireNonNull(code, "code");
            message = Objects.requireNonNull(message, "message");
            details = details == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(details));
        }

        /**
         * Converts this warning to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", code);
            out.put("message", message);
            if (!details.isEmpty()) {
                out.put("details", details);
            }
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Scope and sampling coverage metadata for a pre-commit geometry evaluation.
     *
     * @param mode {@code "scoped"} or {@code "full"}
     * @param checkedTargets number of ArtMesh targets evaluated
     * @param totalTargets total ArtMesh targets in scope (or in the model)
     * @param checkedCoordinates number of parameter coordinate poses evaluated
     * @param totalCoordinates total Cartesian parameter coordinate poses in scope
     * @param sampled {@code true} when target or coordinate caps triggered bounded sampling
     */
    public record Coverage(
            String mode,
            int checkedTargets,
            int totalTargets,
            int checkedCoordinates,
            int totalCoordinates,
            boolean sampled) {

        /**
         * Converts this coverage record to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", mode);
            out.put("checkedTargets", checkedTargets);
            out.put("totalTargets", totalTargets);
            out.put("checkedCoordinates", checkedCoordinates);
            out.put("totalCoordinates", totalCoordinates);
            out.put("sampled", sampled);
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Machine-readable incremental geometry safety report produced before commit.
     *
     * @param safe {@code true} when no new violations were introduced
     * @param policy policy under which the gate ran
     * @param affectedTargets evaluated ArtMesh IDs
     * @param affectedCoordinates evaluated parameter coordinate poses
     * @param newNonFiniteCount newly introduced non-finite coordinate defects
     * @param newInvalidTopologyCount newly introduced invalid topology defects
     * @param newFlipCount newly introduced flipped triangle count
     * @param newDegenerateCount newly introduced zero-area degenerate triangle count
     * @param newCollapseCount newly introduced area-collapsed triangle count
     * @param preexistingNonFiniteCount preexisting baseline non-finite coordinate defects
     * @param preexistingInvalidTopologyCount preexisting baseline invalid topology defects
     * @param preexistingFlipCount preexisting baseline flipped triangle count
     * @param preexistingDegenerateCount preexisting baseline zero-area degenerate triangle count
     * @param preexistingCollapseCount preexisting baseline area-collapsed triangle count
     * @param violations bounded list of newly introduced violations
     * @param warnings non-blocking warnings (sampling limits, preexisting defects, warn_only bypass)
     * @param coverage target and coordinate sampling coverage metadata
     */
    public record SafetyReport(
            boolean safe,
            Policy policy,
            List<String> affectedTargets,
            List<Map<String, Float>> affectedCoordinates,
            int newNonFiniteCount,
            int newInvalidTopologyCount,
            int newFlipCount,
            int newDegenerateCount,
            int newCollapseCount,
            int preexistingNonFiniteCount,
            int preexistingInvalidTopologyCount,
            int preexistingFlipCount,
            int preexistingDegenerateCount,
            int preexistingCollapseCount,
            List<Violation> violations,
            List<Warning> warnings,
            Coverage coverage) {

        /**
         * Creates an immutable safety report.
         *
         * @param safe whether no new violations were introduced
         * @param policy gate policy
         * @param affectedTargets evaluated ArtMesh IDs
         * @param affectedCoordinates evaluated parameter coordinates
         * @param newNonFiniteCount new non-finite count
         * @param newInvalidTopologyCount new invalid topology count
         * @param newFlipCount new flipped triangle count
         * @param newDegenerateCount new zero-area degenerate triangle count
         * @param newCollapseCount new area-collapse triangle count
         * @param preexistingNonFiniteCount preexisting non-finite count
         * @param preexistingInvalidTopologyCount preexisting invalid topology count
         * @param preexistingFlipCount preexisting flipped triangle count
         * @param preexistingDegenerateCount preexisting zero-area degenerate triangle count
         * @param preexistingCollapseCount preexisting area-collapse triangle count
         * @param violations newly introduced violations
         * @param warnings non-blocking warnings
         * @param coverage coverage metadata
         */
        public SafetyReport {
            policy = Objects.requireNonNull(policy, "policy");
            affectedTargets = affectedTargets == null ? List.of() : List.copyOf(affectedTargets);
            affectedCoordinates = affectedCoordinates == null ? List.of() : List.copyOf(affectedCoordinates);
            violations = violations == null ? List.of() : List.copyOf(violations);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            coverage = Objects.requireNonNull(coverage, "coverage");
        }

        /**
         * Converts this safety report to a bounded full JSON-ready map (for rejection errors and
         * evaluated dry-run previews).
         *
         * @return immutable map representation within {@link #MAX_REPORT_BYTES}
         */
        public Map<String, Object> toMap() {
            return buildMap(affectedTargets, affectedCoordinates, violations, warnings, MAX_REPORT_BYTES);
        }

        /**
         * Converts this safety report to a concise summary JSON-ready map attached to successful
         * write responses.
         *
         * @return immutable concise map representation
         */
        public Map<String, Object> toSummaryMap() {
            final List<String> targets = affectedTargets.size() > SUMMARY_MAX_TARGETS
                    ? affectedTargets.subList(0, SUMMARY_MAX_TARGETS)
                    : affectedTargets;
            final List<Map<String, Float>> coords = affectedCoordinates.size() > SUMMARY_MAX_COORDINATES
                    ? affectedCoordinates.subList(0, SUMMARY_MAX_COORDINATES)
                    : affectedCoordinates;
            final List<Violation> v = violations.size() > SUMMARY_MAX_VIOLATIONS
                    ? violations.subList(0, SUMMARY_MAX_VIOLATIONS)
                    : violations;
            final List<Warning> w =
                    warnings.size() > SUMMARY_MAX_WARNINGS ? warnings.subList(0, SUMMARY_MAX_WARNINGS) : warnings;
            return buildMap(targets, coords, v, w, MAX_REPORT_BYTES);
        }

        private Map<String, Object> buildMap(
                final List<String> targets,
                final List<Map<String, Float>> coords,
                final List<Violation> violationList,
                final List<Warning> warningList,
                final int byteBudget) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("safe", safe);
            out.put("policy", policy.wireValue());
            out.put("affectedTargets", List.copyOf(targets));
            final List<List<Map<String, Object>>> serializedCoords = new ArrayList<>(coords.size());
            for (Map<String, Float> coord : coords) {
                serializedCoords.add(coordinateList(coord));
            }
            out.put("affectedCoordinates", List.copyOf(serializedCoords));
            out.put("newNonFiniteCount", newNonFiniteCount);
            out.put("newInvalidTopologyCount", newInvalidTopologyCount);
            out.put("newFlipCount", newFlipCount);
            out.put("newDegenerateCount", newDegenerateCount);
            out.put("newCollapseCount", newCollapseCount);
            out.put("preexistingNonFiniteCount", preexistingNonFiniteCount);
            out.put("preexistingInvalidTopologyCount", preexistingInvalidTopologyCount);
            out.put("preexistingFlipCount", preexistingFlipCount);
            out.put("preexistingDegenerateCount", preexistingDegenerateCount);
            out.put("preexistingCollapseCount", preexistingCollapseCount);
            out.put("coverage", coverage.toMap());

            final List<Map<String, Object>> retainedViolations = new ArrayList<>();
            final List<Map<String, Object>> retainedWarnings = new ArrayList<>();
            out.put("violations", retainedViolations);
            out.put("warnings", retainedWarnings);

            int estimatedBytes = Json.stringify(out).getBytes(StandardCharsets.UTF_8).length;
            for (Violation v : violationList) {
                final Map<String, Object> vm = v.toMap();
                final int entryBytes = Json.stringify(vm).getBytes(StandardCharsets.UTF_8).length + 2;
                if (estimatedBytes + entryBytes > byteBudget) {
                    break;
                }
                retainedViolations.add(vm);
                estimatedBytes += entryBytes;
            }
            for (Warning w : warningList) {
                final Map<String, Object> wm = w.toMap();
                final int entryBytes = Json.stringify(wm).getBytes(StandardCharsets.UTF_8).length + 2;
                if (estimatedBytes + entryBytes > byteBudget) {
                    break;
                }
                retainedWarnings.add(wm);
                estimatedBytes += entryBytes;
            }
            out.put("violations", List.copyOf(retainedViolations));
            out.put("warnings", List.copyOf(retainedWarnings));
            return Collections.unmodifiableMap(out);
        }
    }

    /** Runtime exception thrown inside a transaction boundary to roll back an unsafe geometry write. */
    public static final class GeometrySafetyRejectedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final transient SafetyReport report;

        /**
         * Creates a rejection exception carrying the structured {@link SafetyReport}.
         *
         * @param report geometry safety report explaining the rejection
         */
        public GeometrySafetyRejectedException(final SafetyReport report) {
            super(buildRejectionMessage(Objects.requireNonNull(report, "report")));
            this.report = report;
        }

        /**
         * Returns the structured {@link SafetyReport} that caused rejection.
         *
         * @return safety report
         */
        public SafetyReport report() {
            return report;
        }

        private static String buildRejectionMessage(final SafetyReport report) {
            return "Write rejected by geometry safety gate ("
                    + "nonFinite=" + report.newNonFiniteCount()
                    + ", topology=" + report.newInvalidTopologyCount()
                    + ", flip=" + report.newFlipCount()
                    + ", degenerate=" + report.newDegenerateCount()
                    + ", collapse=" + report.newCollapseCount()
                    + ")";
        }
    }

    /**
     * Captures a lightweight geometry-only baseline snapshot from {@code model}.
     *
     * @param model active Cubism model
     * @return immutable baseline snapshot
     */
    public static McpSoftwarePoseEvaluator.ModelPoseSnapshot captureBaseline(final CubismModel model) {
        return McpSoftwarePoseEvaluator.captureGeometrySnapshot(model);
    }

    /**
     * Captures a lightweight geometry-only baseline snapshot from the active model of {@code cubism},
     * if one is open and accessible.
     *
     * @param cubism Cubism facade (may be {@code null})
     * @return optional baseline snapshot
     */
    public static Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> captureBaseline(final CubismFacade cubism) {
        if (cubism == null) {
            return Optional.empty();
        }
        try {
            final var modelAccess = cubism.model();
            if (modelAccess == null || !modelAccess.isAvailable()) {
                return Optional.empty();
            }
            final CubismModel model = modelAccess.active();
            if (model == null) {
                return Optional.empty();
            }
            return Optional.of(McpSoftwarePoseEvaluator.captureGeometrySnapshot(model));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * Evaluates geometry safety between {@code baseline} and the live post-mutation {@code candidateModel}.
     *
     * @param baseline pre-mutation model pose snapshot
     * @param candidateModel live post-mutation Cubism model
     * @param scope incremental write scope
     * @param policy enforcement policy
     * @return structured safety report
     */
    public SafetyReport evaluate(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final CubismModel candidateModel,
            final Scope scope,
            final Policy policy) {
        final McpSoftwarePoseEvaluator.ModelPoseSnapshot candidate =
                McpSoftwarePoseEvaluator.captureGeometrySnapshot(candidateModel);
        return evaluate(baseline, candidate, scope, policy);
    }

    /**
     * Evaluates geometry safety between {@code baseline} and the active model of {@code cubism}.
     *
     * @param baseline pre-mutation model pose snapshot
     * @param cubism Cubism facade holding the mutated live model
     * @param scope incremental write scope
     * @param policy enforcement policy
     * @return structured safety report
     */
    public SafetyReport evaluate(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final CubismFacade cubism,
            final Scope scope,
            final Policy policy) {
        final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> candidate = captureBaseline(cubism);
        if (candidate.isEmpty()) {
            return emptyReport(policy);
        }
        return evaluate(baseline, candidate.get(), scope, policy);
    }

    /**
     * Evaluates incremental geometry safety between immutable {@code baseline} and {@code candidate}
     * model pose snapshots.
     *
     * @param baseline pre-mutation model pose snapshot
     * @param candidate post-mutation model pose snapshot
     * @param scope incremental write scope
     * @param policy enforcement policy
     * @return structured safety report
     */
    public SafetyReport evaluate(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot candidate,
            final Scope scope,
            final Policy policy) {
        Objects.requireNonNull(baseline, "baseline");
        Objects.requireNonNull(candidate, "candidate");
        final Policy effectivePolicy = policy == null ? Policy.ENFORCE : policy;

        final McpGeometryScopeResolver.ResolvedScope resolved =
                McpGeometryScopeResolver.resolve(baseline, candidate, scope, maxTargets, maxCoordinateSamples);
        if (resolved.targetArtMeshIds().isEmpty()) {
            return new SafetyReport(
                    true,
                    effectivePolicy,
                    List.of(),
                    List.of(),
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    List.of(),
                    resolved.warnings(),
                    new Coverage(
                            resolved.fullScan() ? "full" : "scoped",
                            0,
                            resolved.allModelTargets(),
                            0,
                            0,
                            resolved.samplingLimited()));
        }

        final Set<String> targetSet = new LinkedHashSet<>(resolved.targetArtMeshIds());
        final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiledBase =
                McpSoftwarePoseEvaluator.compileGeometry(baseline, targetSet);
        final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiledCand =
                McpSoftwarePoseEvaluator.compileGeometry(candidate, targetSet);

        final Map<String, float[]> restPositionsById = buildRestPositions(baseline, compiledBase, targetSet);
        final List<Map<String, Float>> coordinates =
                resolved.coordinates().isEmpty() ? List.of(Map.of()) : resolved.coordinates();

        int newNonFinite = 0;
        int newInvalidTopology = 0;
        int newFlip = 0;
        int newDegenerate = 0;
        int newCollapse = 0;
        int preexistingNonFinite = 0;
        int preexistingInvalidTopology = 0;
        int preexistingFlip = 0;
        int preexistingDegenerate = 0;
        int preexistingCollapse = 0;
        final List<Violation> violations = new ArrayList<>();

        for (Map<String, Float> pose : coordinates) {
            final Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> baseMeshes =
                    indexById(McpSoftwarePoseEvaluator.evaluateGeometry(compiledBase, pose));
            final Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> candMeshes =
                    indexById(McpSoftwarePoseEvaluator.evaluateGeometry(compiledCand, pose));

            for (String targetId : resolved.targetArtMeshIds()) {
                final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh candMesh = candMeshes.get(targetId);
                if (candMesh == null) {
                    continue;
                }
                final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh baseMesh = baseMeshes.get(targetId);
                final float[] restPos = resolveRestPositions(targetId, restPositionsById, baseMesh, candMesh);
                final MeshDefectState baseState = baseMesh == null
                        ? MeshDefectState.CLEAN
                        : analyzeMesh(baseMesh.positions(), restPos, baseMesh.indices());
                final MeshDefectState candState = analyzeMesh(candMesh.positions(), restPos, candMesh.indices());

                preexistingNonFinite += baseState.nonFiniteCount;
                preexistingInvalidTopology += baseState.invalidTopologyCount;
                preexistingFlip += baseState.flippedTriangles.cardinality();
                preexistingDegenerate += baseState.degenerateTriangles.cardinality();
                preexistingCollapse += baseState.collapseTriangles.cardinality();

                final int deltaNonFinite = Math.max(0, candState.nonFiniteCount - baseState.nonFiniteCount);
                if (deltaNonFinite > 0) {
                    newNonFinite += deltaNonFinite;
                    addViolationIfRoom(
                            violations,
                            new Violation(
                                    Reason.GEOMETRY_NON_FINITE,
                                    targetId,
                                    candMesh.name(),
                                    pose,
                                    List.of(),
                                    deltaNonFinite,
                                    baseState.nonFiniteCount,
                                    candState.nonFiniteCount,
                                    "ArtMesh '" + targetId + "' introduced " + deltaNonFinite
                                            + " non-finite vertex coordinate(s)."));
                }

                final int deltaTopology = Math.max(0, candState.invalidTopologyCount - baseState.invalidTopologyCount);
                if (deltaTopology > 0) {
                    newInvalidTopology += deltaTopology;
                    addViolationIfRoom(
                            violations,
                            new Violation(
                                    Reason.GEOMETRY_INVALID_TOPOLOGY,
                                    targetId,
                                    candMesh.name(),
                                    pose,
                                    boundedIndices(candState.invalidTopologyTriangles, maxTrianglesPerViolation),
                                    deltaTopology,
                                    baseState.invalidTopologyCount,
                                    candState.invalidTopologyCount,
                                    "ArtMesh '" + targetId + "' introduced " + deltaTopology
                                            + " invalid topology defect(s)."));
                }

                final BitSet newlyFlipped = difference(candState.flippedTriangles, baseState.flippedTriangles);
                final int deltaFlip = newlyFlipped.cardinality();
                if (deltaFlip > 0) {
                    newFlip += deltaFlip;
                    addViolationIfRoom(
                            violations,
                            new Violation(
                                    Reason.GEOMETRY_NEW_FLIP,
                                    targetId,
                                    candMesh.name(),
                                    pose,
                                    boundedIndices(newlyFlipped, maxTrianglesPerViolation),
                                    deltaFlip,
                                    baseState.flippedTriangles.cardinality(),
                                    candState.flippedTriangles.cardinality(),
                                    "ArtMesh '" + targetId + "' introduced " + deltaFlip
                                            + " newly flipped triangle(s)."));
                }

                final BitSet newlyDegenerate = difference(candState.degenerateTriangles, baseState.degenerateTriangles);
                final int deltaDegenerate = newlyDegenerate.cardinality();
                if (deltaDegenerate > 0) {
                    newDegenerate += deltaDegenerate;
                    addViolationIfRoom(
                            violations,
                            new Violation(
                                    Reason.GEOMETRY_NEW_DEGENERATE,
                                    targetId,
                                    candMesh.name(),
                                    pose,
                                    boundedIndices(newlyDegenerate, maxTrianglesPerViolation),
                                    deltaDegenerate,
                                    baseState.degenerateTriangles.cardinality(),
                                    candState.degenerateTriangles.cardinality(),
                                    "ArtMesh '" + targetId + "' introduced " + deltaDegenerate
                                            + " newly zero-area degenerate triangle(s)."));
                }

                final BitSet newlyCollapsed = difference(candState.collapseTriangles, baseState.collapseTriangles);
                final int deltaCollapse = newlyCollapsed.cardinality();
                if (deltaCollapse > 0) {
                    newCollapse += deltaCollapse;
                    addViolationIfRoom(
                            violations,
                            new Violation(
                                    Reason.GEOMETRY_NEW_COLLAPSE,
                                    targetId,
                                    candMesh.name(),
                                    pose,
                                    boundedIndices(newlyCollapsed, maxTrianglesPerViolation),
                                    deltaCollapse,
                                    baseState.collapseTriangles.cardinality(),
                                    candState.collapseTriangles.cardinality(),
                                    "ArtMesh '" + targetId + "' introduced " + deltaCollapse
                                            + " newly area-collapsed triangle(s)."));
                }
            }
        }

        final boolean safe =
                newNonFinite == 0 && newInvalidTopology == 0 && newFlip == 0 && newDegenerate == 0 && newCollapse == 0;
        final List<Warning> warnings = new ArrayList<>(resolved.warnings());
        final int totalPreexisting = preexistingNonFinite
                + preexistingInvalidTopology
                + preexistingFlip
                + preexistingDegenerate
                + preexistingCollapse;
        if (totalPreexisting > 0) {
            warnings.add(new Warning(
                    WARNING_PREEXISTING_DEFECTS,
                    "Observed preexisting baseline geometry defects on affected targets; only newly introduced regressions are gated.",
                    Map.of(
                            "preexistingNonFiniteCount",
                            preexistingNonFinite,
                            "preexistingInvalidTopologyCount",
                            preexistingInvalidTopology,
                            "preexistingFlipCount",
                            preexistingFlip,
                            "preexistingDegenerateCount",
                            preexistingDegenerate,
                            "preexistingCollapseCount",
                            preexistingCollapse)));
        }
        if (!safe && effectivePolicy == Policy.WARN_ONLY) {
            warnings.add(new Warning(
                    WARNING_WARN_ONLY_BYPASS,
                    "Geometry safety violations detected but allowed to commit because geometrySafety='warn_only' was explicitly requested.",
                    Map.of("violationCount", violations.size())));
        }

        final Coverage coverage = new Coverage(
                resolved.fullScan() ? "full" : "scoped",
                resolved.targetArtMeshIds().size(),
                resolved.fullScan() ? resolved.allModelTargets() : resolved.totalAffectedTargets(),
                coordinates.size(),
                resolved.totalCoordinates(),
                resolved.samplingLimited());

        return new SafetyReport(
                safe,
                effectivePolicy,
                resolved.targetArtMeshIds(),
                coordinates,
                newNonFinite,
                newInvalidTopology,
                newFlip,
                newDegenerate,
                newCollapse,
                preexistingNonFinite,
                preexistingInvalidTopology,
                preexistingFlip,
                preexistingDegenerate,
                preexistingCollapse,
                violations,
                warnings,
                coverage);
    }

    /**
     * Throws {@link GeometrySafetyRejectedException} when {@code report} is unsafe and
     * {@code policy} is {@link Policy#ENFORCE}.
     *
     * @param report evaluated safety report
     * @param policy enforcement policy
     */
    public static void enforceIfNeeded(final SafetyReport report, final Policy policy) {
        if (report != null && !report.safe() && (policy == null || policy == Policy.ENFORCE)) {
            throw new GeometrySafetyRejectedException(report);
        }
    }

    /**
     * Returns an empty safe report when no active model or targets exist.
     *
     * @param policy enforcement policy
     * @return empty safe report
     */
    public static SafetyReport emptyReport(final Policy policy) {
        return new SafetyReport(
                true,
                policy == null ? Policy.ENFORCE : policy,
                List.of(),
                List.of(),
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                List.of(),
                List.of(),
                new Coverage("scoped", 0, 0, 0, 0, false));
    }

    /**
     * Returns the JSON Schema for the optional {@code geometrySafety} input argument.
     *
     * @return immutable JSON Schema map
     */
    public static Map<String, Object> policyInputSchema() {
        return Map.of(
                "type",
                "string",
                "enum",
                List.of("enforce", "warn_only"),
                "description",
                "Pre-commit incremental geometry safety gate policy: 'enforce' (default, rolls back on new NaN/topology/flip/degenerate/collapse regressions) or 'warn_only' (allows write while returning full safetyReport diagnostics).");
    }

    private static List<Map<String, Object>> coordinateList(final Map<String, Float> coordinates) {
        if (coordinates == null || coordinates.isEmpty()) {
            return List.of();
        }
        final List<Map<String, Object>> out = new ArrayList<>(coordinates.size());
        for (Map.Entry<String, Float> entry : coordinates.entrySet()) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("parameterId", entry.getKey());
            item.put("value", entry.getValue());
            out.add(Collections.unmodifiableMap(item));
        }
        return List.copyOf(out);
    }

    /**
     * Returns the JSON Schema for the structured {@code safetyReport} output field.
     *
     * @return immutable JSON Schema map
     */
    public static Map<String, Object> safetyReportSchema() {
        final Map<String, Object> coordEntryProps = new LinkedHashMap<>();
        coordEntryProps.put("parameterId", Map.of("type", "string"));
        coordEntryProps.put("value", Map.of("type", "number"));
        final Map<String, Object> coordEntrySchema = new LinkedHashMap<>();
        coordEntrySchema.put("type", "object");
        coordEntrySchema.put("properties", Collections.unmodifiableMap(coordEntryProps));
        coordEntrySchema.put("required", List.of("parameterId", "value"));
        coordEntrySchema.put("additionalProperties", false);
        final Map<String, Object> coordPoseSchema =
                Map.of("type", "array", "items", Collections.unmodifiableMap(coordEntrySchema));

        final Map<String, Object> violationProps = new LinkedHashMap<>();
        violationProps.put(
                "reason",
                Map.of(
                        "type",
                        "string",
                        "enum",
                        List.of(
                                Reason.GEOMETRY_NON_FINITE.name(),
                                Reason.GEOMETRY_INVALID_TOPOLOGY.name(),
                                Reason.GEOMETRY_NEW_FLIP.name(),
                                Reason.GEOMETRY_NEW_DEGENERATE.name(),
                                Reason.GEOMETRY_NEW_COLLAPSE.name())));
        violationProps.put("targetId", Map.of("type", "string"));
        violationProps.put("targetName", Map.of("type", "string"));
        violationProps.put("coordinates", coordPoseSchema);
        violationProps.put("triangleIndices", Map.of("type", "array", "items", Map.of("type", "integer")));
        violationProps.put("count", Map.of("type", "integer", "minimum", 0));
        violationProps.put("baselineCount", Map.of("type", "integer", "minimum", 0));
        violationProps.put("candidateCount", Map.of("type", "integer", "minimum", 0));
        violationProps.put("message", Map.of("type", "string"));

        final Map<String, Object> violationSchema = new LinkedHashMap<>();
        violationSchema.put("type", "object");
        violationSchema.put("properties", Collections.unmodifiableMap(violationProps));
        violationSchema.put(
                "required",
                List.of(
                        "reason",
                        "targetId",
                        "targetName",
                        "coordinates",
                        "triangleIndices",
                        "count",
                        "baselineCount",
                        "candidateCount",
                        "message"));
        violationSchema.put("additionalProperties", false);

        final Map<String, Object> warningDetailProps = new LinkedHashMap<>();
        warningDetailProps.put("checkedTargets", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("totalTargets", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("checkedCoordinates", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("totalCoordinates", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingFlipCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingDegenerateCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("preexistingCollapseCount", Map.of("type", "integer", "minimum", 0));
        warningDetailProps.put("violationCount", Map.of("type", "integer", "minimum", 0));
        final Map<String, Object> warningDetailsSchema = new LinkedHashMap<>();
        warningDetailsSchema.put("type", "object");
        warningDetailsSchema.put("properties", Collections.unmodifiableMap(warningDetailProps));
        warningDetailsSchema.put("additionalProperties", false);

        final Map<String, Object> warningProps = new LinkedHashMap<>();
        warningProps.put("code", Map.of("type", "string"));
        warningProps.put("message", Map.of("type", "string"));
        warningProps.put("details", Collections.unmodifiableMap(warningDetailsSchema));
        final Map<String, Object> warningSchema = new LinkedHashMap<>();
        warningSchema.put("type", "object");
        warningSchema.put("properties", Collections.unmodifiableMap(warningProps));
        warningSchema.put("required", List.of("code", "message"));
        warningSchema.put("additionalProperties", false);

        final Map<String, Object> coverageProps = new LinkedHashMap<>();
        coverageProps.put("mode", Map.of("type", "string", "enum", List.of("scoped", "full")));
        coverageProps.put("checkedTargets", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("totalTargets", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("checkedCoordinates", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("totalCoordinates", Map.of("type", "integer", "minimum", 0));
        coverageProps.put("sampled", Map.of("type", "boolean"));
        final Map<String, Object> coverageSchema = new LinkedHashMap<>();
        coverageSchema.put("type", "object");
        coverageSchema.put("properties", Collections.unmodifiableMap(coverageProps));
        coverageSchema.put(
                "required",
                List.of("mode", "checkedTargets", "totalTargets", "checkedCoordinates", "totalCoordinates", "sampled"));
        coverageSchema.put("additionalProperties", false);

        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("safe", Map.of("type", "boolean"));
        props.put("policy", Map.of("type", "string", "enum", List.of("enforce", "warn_only")));
        props.put("affectedTargets", Map.of("type", "array", "items", Map.of("type", "string")));
        props.put("affectedCoordinates", Map.of("type", "array", "items", coordPoseSchema));
        props.put("newNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        props.put("newInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        props.put("newFlipCount", Map.of("type", "integer", "minimum", 0));
        props.put("newDegenerateCount", Map.of("type", "integer", "minimum", 0));
        props.put("newCollapseCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingNonFiniteCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingInvalidTopologyCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingFlipCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingDegenerateCount", Map.of("type", "integer", "minimum", 0));
        props.put("preexistingCollapseCount", Map.of("type", "integer", "minimum", 0));
        props.put("violations", Map.of("type", "array", "items", Collections.unmodifiableMap(violationSchema)));
        props.put("warnings", Map.of("type", "array", "items", Collections.unmodifiableMap(warningSchema)));
        props.put("coverage", Collections.unmodifiableMap(coverageSchema));

        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "object");
        root.put("properties", Collections.unmodifiableMap(props));
        root.put(
                "required",
                List.of(
                        "safe",
                        "policy",
                        "affectedTargets",
                        "affectedCoordinates",
                        "newNonFiniteCount",
                        "newInvalidTopologyCount",
                        "newFlipCount",
                        "newDegenerateCount",
                        "newCollapseCount",
                        "preexistingNonFiniteCount",
                        "preexistingInvalidTopologyCount",
                        "preexistingFlipCount",
                        "preexistingDegenerateCount",
                        "preexistingCollapseCount",
                        "violations",
                        "warnings",
                        "coverage"));
        root.put("additionalProperties", false);
        return Collections.unmodifiableMap(root);
    }

    // ---- Internal mesh defect analysis --------------------------------------

    private record MeshDefectState(
            int nonFiniteCount,
            int invalidTopologyCount,
            BitSet invalidTopologyTriangles,
            BitSet flippedTriangles,
            BitSet degenerateTriangles,
            BitSet collapseTriangles) {
        static final MeshDefectState CLEAN =
                new MeshDefectState(0, 0, new BitSet(), new BitSet(), new BitSet(), new BitSet());
    }

    private MeshDefectState analyzeMesh(final float[] evalPos, final float[] restPos, final int[] indices) {
        int nonFiniteCount = 0;
        if (evalPos != null) {
            for (float v : evalPos) {
                if (!Float.isFinite(v)) {
                    nonFiniteCount++;
                }
            }
        }

        int invalidTopologyCount = 0;
        final BitSet invalidTopoTris = new BitSet();
        if (evalPos == null || evalPos.length < 6 || (evalPos.length % 2) != 0) {
            invalidTopologyCount++;
        }
        if (indices == null || indices.length < 3 || (indices.length % 3) != 0) {
            invalidTopologyCount++;
        }

        final int vertexCount = evalPos == null ? 0 : evalPos.length / 2;
        if (indices != null) {
            for (int t = 0, triIndex = 0; t + 2 < indices.length; t += 3, triIndex++) {
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0
                        || i1 < 0
                        || i2 < 0
                        || i0 >= vertexCount
                        || i1 >= vertexCount
                        || i2 >= vertexCount
                        || i0 == i1
                        || i1 == i2
                        || i2 == i0) {
                    invalidTopologyCount++;
                    invalidTopoTris.set(triIndex);
                }
            }
        }

        final BitSet flipped = new BitSet();
        final BitSet degenerate = new BitSet();
        final BitSet collapsed = new BitSet();

        if (evalPos != null
                && restPos != null
                && indices != null
                && restPos.length == evalPos.length
                && evalPos.length >= 6
                && indices.length >= 3) {
            McpEvaluatedMeshQuality.evaluateMesh(
                    "",
                    "",
                    evalPos,
                    restPos,
                    indices,
                    thresholds,
                    0,
                    (triIndex, i0, i1, i2, inverted, isDegenerate, strain, stretch, minAngle, aspect) -> {
                        if (inverted) {
                            flipped.set(triIndex);
                        } else if (isDegenerate) {
                            final double evalArea = Math.abs(McpEvaluatedMeshQuality.signedDoubleArea(
                                    evalPos[i0 * 2],
                                    evalPos[i0 * 2 + 1],
                                    evalPos[i1 * 2],
                                    evalPos[i1 * 2 + 1],
                                    evalPos[i2 * 2],
                                    evalPos[i2 * 2 + 1]));
                            if (evalArea <= McpEvaluatedMeshQuality.MIN_AREA_EPSILON) {
                                degenerate.set(triIndex);
                            } else {
                                collapsed.set(triIndex);
                            }
                        }
                    });
        }

        return new MeshDefectState(
                nonFiniteCount, invalidTopologyCount, invalidTopoTris, flipped, degenerate, collapsed);
    }

    private static Map<String, float[]> buildRestPositions(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiledBase,
            final Set<String> targetSet) {
        final Map<String, Float> defaultParams =
                new HashMap<>(baseline.parametersById().size());
        for (McpSoftwarePoseEvaluator.ParameterSpec spec :
                baseline.parametersById().values()) {
            defaultParams.put(spec.id(), spec.defaultValue());
        }
        final Map<String, float[]> rest = new HashMap<>(targetSet.size());
        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh mesh :
                McpSoftwarePoseEvaluator.evaluateGeometry(compiledBase, defaultParams)) {
            if (targetSet.contains(mesh.id()) && mesh.positions() != null && mesh.positions().length >= 6) {
                rest.put(mesh.id(), mesh.positions());
            }
        }
        return rest;
    }

    private static float[] resolveRestPositions(
            final String targetId,
            final Map<String, float[]> restPositionsById,
            final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh baseMesh,
            final McpSoftwarePoseEvaluator.EvaluatedGeometryMesh candMesh) {
        final float[] rest = restPositionsById.get(targetId);
        if (rest != null && candMesh.positions() != null && rest.length == candMesh.positions().length) {
            return rest;
        }
        if (baseMesh != null
                && baseMesh.positions() != null
                && candMesh.positions() != null
                && baseMesh.positions().length == candMesh.positions().length) {
            return baseMesh.positions();
        }
        return candMesh.positions();
    }

    private static Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> indexById(
            final List<McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> meshes) {
        final Map<String, McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> map = new HashMap<>(meshes.size());
        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh m : meshes) {
            map.put(m.id(), m);
        }
        return map;
    }

    private static BitSet difference(final BitSet candidate, final BitSet baseline) {
        final BitSet delta = (BitSet) candidate.clone();
        delta.andNot(baseline);
        return delta;
    }

    private static List<Integer> boundedIndices(final BitSet bits, final int limit) {
        if (bits.isEmpty()) {
            return List.of();
        }
        final List<Integer> out = new ArrayList<>(Math.min(limit, bits.cardinality()));
        for (int idx = bits.nextSetBit(0); idx >= 0 && out.size() < limit; idx = bits.nextSetBit(idx + 1)) {
            out.add(idx);
        }
        return List.copyOf(out);
    }

    private void addViolationIfRoom(final List<Violation> violations, final Violation violation) {
        if (violations.size() < maxViolations) {
            violations.add(violation);
        }
    }
}
