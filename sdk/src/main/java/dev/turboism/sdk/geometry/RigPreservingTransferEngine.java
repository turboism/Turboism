package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-Java planner that transfers ordinary keyforms, morph keyforms, and Glue vertex bindings
 * across a {@link LocalMeshTopologyKernel.Result} while validating multi-shape triangle convexity.
 *
 * <p>All calculations are deterministic and side-effect free. Callers validate {@link TransferPlan#admitted()}
 * before starting any host mutation.</p>
 */
public final class RigPreservingTransferEngine {

    /** Maximum number of non-default ordinary keyforms admitted in one compare-and-set batch. */
    public static final int MAX_ORDINARY_KEYFORMS = 4096;
    /** Maximum total vertex coordinate entries admitted in one ordinary keyform batch. */
    public static final long MAX_ORDINARY_VERTEX_COORDINATES = 2_000_000L;

    private static final double MIN_TRIANGLE_AREA = 1.0e-7;
    private static final double MIN_EDGE_LENGTH = 1.0e-5;
    private static final float DEFAULT_COORD_EPS = 1.0e-5F;
    private static final double HALF = 0.5;
    private static final int TRIANGLE_STRIDE = LocalMeshTopologyKernel.TRIANGLE_STRIDE;

    private RigPreservingTransferEngine() {}

    /** Policy controlling how convexity or degeneracy violations affect admission. */
    public enum ValidationMode {
        /** Rejects the edit when any triangle is inverted or degenerate in any shape. */
        STRICT,
        /** Records diagnostics as warnings while still admitting the transfer plan. */
        WARN
    }

    /** Policy controlling how Glue seam bindings respond when bound vertices are deleted. */
    public enum GlueMigrationPolicy {
        /** Remaps preserved/merged vertices, interpolates split seam edges, and drops lost bindings. */
        REMAP_AND_INTERPOLATE,
        /** Rejects the entire edit whenever any bound Glue seam vertex would be lost. */
        STRICT_REJECT_ON_SEAM_LOSS
    }

    /**
     * Detached snapshot of one Glue relation referencing the target ArtMesh.
     *
     * @param glueId Glue identifier
     * @param targetIsDrawableA whether the edited ArtMesh is {@code drawableA}
     * @param targetIsDrawableB whether the edited ArtMesh is {@code drawableB}
     * @param bindings current Glue vertex bindings
     */
    public record GlueInput(
            GlueId glueId, boolean targetIsDrawableA, boolean targetIsDrawableB, List<GlueVertexBinding> bindings) {

        /**
         * Validates and defensively copies Glue input fields.
         *
         * @param glueId Glue identifier
         * @param targetIsDrawableA whether the target is drawableA
         * @param targetIsDrawableB whether the target is drawableB
         * @param bindings current Glue vertex bindings
         */
        public GlueInput {
            Objects.requireNonNull(glueId, "glueId");
            bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        }
    }

    /**
     * One triangle convexity or degeneracy violation detected on a specific shape.
     *
     * @param shapeKind {@code "rest"}, {@code "ordinary_keyform"}, or {@code "morph_keyform"}
     * @param formGuid stored form GUID, or {@code null} for the rest source pose
     * @param coordinates ordinary keyform coordinate tuple, empty for rest or morph shapes
     * @param morphParameterGuid morph parameter GUID, or {@code null} for non-morph shapes
     * @param morphKeyValue morph key value, or {@code null} for non-morph shapes
     * @param triangleIndex zero-based triangle index in the candidate topology, or {@code -1} for outline errors
     * @param signedArea signed triangle area in this shape
     * @param reason stable machine-readable reason ({@code INVERTED_TRIANGLE}, {@code DEGENERATE_AREA},
     *     {@code DEGENERATE_EDGE}, or {@code EMPTY_OUTLINE})
     */
    public record ConvexityViolation(
            String shapeKind,
            String formGuid,
            List<ArtMeshAuthoringSnapshot.Coordinate> coordinates,
            String morphParameterGuid,
            Float morphKeyValue,
            int triangleIndex,
            double signedArea,
            String reason) {

        /**
         * Validates and defensively copies violation fields.
         *
         * @param shapeKind shape category
         * @param formGuid stored form GUID or null
         * @param coordinates coordinate list
         * @param morphParameterGuid morph parameter GUID or null
         * @param morphKeyValue morph key value or null
         * @param triangleIndex triangle index
         * @param signedArea signed area
         * @param reason violation reason
         */
        public ConvexityViolation {
            Objects.requireNonNull(shapeKind, "shapeKind");
            coordinates = coordinates == null ? List.of() : List.copyOf(coordinates);
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Aggregate convexity validation report across rest pose, ordinary keyforms, and morph keyforms.
     *
     * @param valid {@code true} when zero violations were found
     * @param checkedShapes total number of shapes inspected
     * @param violations immutable list of detected violations
     */
    public record ConvexityReport(boolean valid, int checkedShapes, List<ConvexityViolation> violations) {

        /**
         * Validates and defensively copies the violation list.
         *
         * @param valid whether all shapes passed
         * @param checkedShapes number of shapes checked
         * @param violations list of violations
         */
        public ConvexityReport {
            violations = List.copyOf(Objects.requireNonNull(violations, "violations"));
        }
    }

    /**
     * Planned absolute position update for one existing non-basic morph keyform.
     *
     * @param parameterGuid native morph parameter GUID
     * @param keyValue positive morph key value in {@code (0, 1]}
     * @param formGuid stored morph form GUID
     * @param positions transferred absolute vertex positions
     */
    public record MorphKeyformTransfer(String parameterGuid, float keyValue, String formGuid, List<Point2> positions) {

        /**
         * Validates and defensively copies morph transfer fields.
         *
         * @param parameterGuid native parameter GUID
         * @param keyValue morph key value
         * @param formGuid stored form GUID
         * @param positions transferred positions
         */
        public MorphKeyformTransfer {
            Objects.requireNonNull(parameterGuid, "parameterGuid");
            Objects.requireNonNull(formGuid, "formGuid");
            positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
        }
    }

    /**
     * Planned Glue vertex-binding migration for one Glue referencing the edited ArtMesh.
     *
     * @param glueId Glue identifier
     * @param nextBindings remapped and interpolated vertex bindings
     * @param remappedCount number of original bindings remapped to new indices
     * @param interpolatedCount number of new bindings synthesized along split seam edges
     * @param droppedCount number of original bindings dropped due to deleted vertices
     * @param lostSeamVertices number of lost seam vertex references
     */
    public record GlueTransfer(
            GlueId glueId,
            List<GlueVertexBinding> nextBindings,
            int remappedCount,
            int interpolatedCount,
            int droppedCount,
            int lostSeamVertices) {

        /**
         * Validates and defensively copies Glue transfer fields.
         *
         * @param glueId Glue identifier
         * @param nextBindings remapped bindings
         * @param remappedCount remapped count
         * @param interpolatedCount interpolated count
         * @param droppedCount dropped count
         * @param lostSeamVertices lost seam vertex count
         */
        public GlueTransfer {
            Objects.requireNonNull(glueId, "glueId");
            nextBindings = List.copyOf(Objects.requireNonNull(nextBindings, "nextBindings"));
        }
    }

    /**
     * Complete rig-preserving transfer plan ready for atomic transaction execution or dry-run reporting.
     *
     * @param nextSourceGeometry replacement source geometry
     * @param ordinaryKeyformUpdates non-default ordinary keyform updates
     * @param morphKeyformUpdates non-basic morph keyform updates
     * @param glueUpdates migrated Glue binding updates
     * @param convexityReport full-shape convexity validation report
     * @param admitted {@code true} when all fail-closed checks passed
     * @param blockingErrorCode machine-readable blocking error code when {@code !admitted}, else {@code null}
     * @param blockingErrors human-readable blocking error details
     * @param warnings non-blocking diagnostic warnings
     */
    public record TransferPlan(
            ArtMeshGeometry nextSourceGeometry,
            List<ArtMeshKeyformPositions> ordinaryKeyformUpdates,
            List<MorphKeyformTransfer> morphKeyformUpdates,
            List<GlueTransfer> glueUpdates,
            ConvexityReport convexityReport,
            boolean admitted,
            String blockingErrorCode,
            List<String> blockingErrors,
            List<String> warnings) {

        /**
         * Validates and defensively copies transfer plan collections.
         *
         * @param nextSourceGeometry replacement source geometry
         * @param ordinaryKeyformUpdates ordinary keyform updates
         * @param morphKeyformUpdates morph keyform updates
         * @param glueUpdates glue updates
         * @param convexityReport convexity report
         * @param admitted admission flag
         * @param blockingErrorCode blocking error code or null
         * @param blockingErrors blocking errors
         * @param warnings diagnostic warnings
         */
        public TransferPlan {
            Objects.requireNonNull(nextSourceGeometry, "nextSourceGeometry");
            ordinaryKeyformUpdates =
                    List.copyOf(Objects.requireNonNull(ordinaryKeyformUpdates, "ordinaryKeyformUpdates"));
            morphKeyformUpdates = List.copyOf(Objects.requireNonNull(morphKeyformUpdates, "morphKeyformUpdates"));
            glueUpdates = List.copyOf(Objects.requireNonNull(glueUpdates, "glueUpdates"));
            Objects.requireNonNull(convexityReport, "convexityReport");
            blockingErrors = List.copyOf(Objects.requireNonNull(blockingErrors, "blockingErrors"));
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    /**
     * Plans a complete rig-preserving topology transfer for {@code snapshot} and {@code glues}.
     *
     * @param snapshot detached stored authoring snapshot of the target ArtMesh
     * @param topologyResult output of {@link LocalMeshTopologyKernel}
     * @param glues detached snapshots of all Glues referencing the target ArtMesh
     * @param validationMode strict or warn convexity validation mode
     * @param gluePolicy seam migration policy for deleted Glue vertices
     * @return immutable transfer plan including convexity report and fail-closed admission status
     */
    public static TransferPlan plan(
            final ArtMeshAuthoringSnapshot snapshot,
            final LocalMeshTopologyKernel.Result topologyResult,
            final List<GlueInput> glues,
            final ValidationMode validationMode,
            final GlueMigrationPolicy gluePolicy) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(topologyResult, "topologyResult");
        Objects.requireNonNull(glues, "glues");
        Objects.requireNonNull(validationMode, "validationMode");
        Objects.requireNonNull(gluePolicy, "gluePolicy");

        final ArtMeshGeometry nextGeometry =
                new ArtMeshGeometry(topologyResult.positions(), topologyResult.uvs(), topologyResult.triangleIndices());
        final List<String> blockingErrors = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        String blockingCode = null;

        // 1. Vertex budget check
        final int nextVertCount = topologyResult.positions().size();
        if (nextVertCount > LocalMeshTopologyKernel.MAX_VERTICES) {
            blockingCode = "BUDGET_EXCEEDED";
            blockingErrors.add("Result vertex count " + nextVertCount + " exceeds maximum "
                    + LocalMeshTopologyKernel.MAX_VERTICES);
        }

        // 2. Shared keyform & morph domain check (fail-closed)
        final Map<String, ArtMeshAuthoringSnapshot.Form> formsByGuid =
                new HashMap<>(snapshot.forms().size());
        for (final ArtMeshAuthoringSnapshot.Form form : snapshot.forms()) {
            formsByGuid.put(form.formGuid(), form);
        }
        final Map<String, Integer> formRefCounts = new HashMap<>();
        for (final ArtMeshAuthoringSnapshot.Cell cell : snapshot.cells()) {
            formRefCounts.merge(cell.formGuid(), 1, Integer::sum);
        }
        for (final ArtMeshAuthoringSnapshot.MorphKey morphKey : snapshot.morphKeys()) {
            formRefCounts.merge(morphKey.formGuid(), 1, Integer::sum);
        }
        for (final Map.Entry<String, Integer> entry : formRefCounts.entrySet()) {
            if (entry.getValue() > 1) {
                if (blockingCode == null) {
                    blockingCode = "UNSUPPORTED_DOMAIN";
                }
                blockingErrors.add("Shared keyform detected for formGuid=" + entry.getKey()
                        + "; rig-preserving topology edit refuses shared forms");
            }
        }
        for (final ArtMeshAuthoringSnapshot.MorphKey morphKey : snapshot.morphKeys()) {
            final Optional<Float> kv = morphKey.keyValue();
            if (kv.isEmpty() || !Float.isFinite(kv.get()) || kv.get() <= 0.0F || kv.get() > 1.0F) {
                if (blockingCode == null) {
                    blockingCode = "UNSUPPORTED_DOMAIN";
                }
                blockingErrors.add("Unsupported morph key for parameterGuid=" + morphKey.parameterGuid()
                        + " (requires finite keyValue in (0, 1])");
            }
        }

        // 3. Interpolate ordinary keyforms and morph keyforms using VertexProvenance
        final List<VertexProvenance> provenances = topologyResult.provenances();
        final List<Integer> indices = topologyResult.triangleIndices();
        final List<ConvexityViolation> violations = new ArrayList<>();
        int checkedShapes = 0;

        // 3a. Validate rest pose
        checkedShapes++;
        validateShapeConvexity("rest", null, List.of(), null, null, topologyResult.positions(), indices, violations);
        if (LocalMeshTopologyKernel.extractOutlineEdges(indices).isEmpty()) {
            violations.add(new ConvexityViolation("rest", null, List.of(), null, null, -1, 0.0, "EMPTY_OUTLINE"));
        }

        // 3b. Interpolate and validate ordinary cells
        final List<ArtMeshKeyformPositions> ordinaryUpdates = new ArrayList<>();
        for (final ArtMeshAuthoringSnapshot.Cell cell : snapshot.cells()) {
            final ArtMeshAuthoringSnapshot.Form form = formsByGuid.get(cell.formGuid());
            if (form == null) {
                continue;
            }
            final List<Point2> transferred = interpolatePositions(form.positions(), provenances);
            checkedShapes++;
            validateShapeConvexity(
                    "ordinary_keyform",
                    cell.formGuid(),
                    cell.coordinates(),
                    null,
                    null,
                    transferred,
                    indices,
                    violations);
            if (!isDefaultCell(snapshot.axes(), cell)) {
                ordinaryUpdates.add(new ArtMeshKeyformPositions(cell.coordinates(), cell.formGuid(), transferred));
            }
        }

        // Ordinary batch budget check
        if (ordinaryUpdates.size() > MAX_ORDINARY_KEYFORMS) {
            if (blockingCode == null) {
                blockingCode = "BUDGET_EXCEEDED";
            }
            blockingErrors.add(
                    "Ordinary keyform count " + ordinaryUpdates.size() + " exceeds budget " + MAX_ORDINARY_KEYFORMS);
        }
        final long totalOrdinaryCoords = (long) ordinaryUpdates.size() * nextVertCount;
        if (totalOrdinaryCoords > MAX_ORDINARY_VERTEX_COORDINATES) {
            if (blockingCode == null) {
                blockingCode = "BUDGET_EXCEEDED";
            }
            blockingErrors.add("Ordinary keyform vertex coordinate count " + totalOrdinaryCoords + " exceeds budget "
                    + MAX_ORDINARY_VERTEX_COORDINATES);
        }

        // 3c. Interpolate and validate morph keyforms
        final List<MorphKeyformTransfer> morphUpdates = new ArrayList<>();
        for (final ArtMeshAuthoringSnapshot.MorphKey morphKey : snapshot.morphKeys()) {
            final ArtMeshAuthoringSnapshot.Form form = formsByGuid.get(morphKey.formGuid());
            if (form == null || morphKey.keyValue().isEmpty()) {
                continue;
            }
            final float keyValue = morphKey.keyValue().get();
            final List<Point2> transferred = interpolatePositions(form.positions(), provenances);
            checkedShapes++;
            validateShapeConvexity(
                    "morph_keyform",
                    morphKey.formGuid(),
                    List.of(),
                    morphKey.parameterGuid(),
                    keyValue,
                    transferred,
                    indices,
                    violations);
            morphUpdates.add(
                    new MorphKeyformTransfer(morphKey.parameterGuid(), keyValue, morphKey.formGuid(), transferred));
        }

        final ConvexityReport convexityReport = new ConvexityReport(violations.isEmpty(), checkedShapes, violations);
        if (!violations.isEmpty()) {
            final String summary = "Detected " + violations.size() + " convexity/degeneracy violation(s) across "
                    + checkedShapes + " shape(s)";
            if (validationMode == ValidationMode.STRICT) {
                if (blockingCode == null) {
                    blockingCode = "CONVEXITY_VIOLATION";
                }
                blockingErrors.add(summary);
            } else {
                warnings.add(summary);
            }
        }

        // 4. Migrate Glue vertex bindings
        final List<GlueTransfer> glueTransfers = migrateGlues(glues, provenances, gluePolicy, blockingErrors, warnings);
        if (gluePolicy == GlueMigrationPolicy.STRICT_REJECT_ON_SEAM_LOSS) {
            for (final GlueTransfer gt : glueTransfers) {
                if (gt.lostSeamVertices() > 0 && blockingCode == null) {
                    blockingCode = "GLUE_SEAM_LOSS";
                }
            }
        }

        final boolean admitted = blockingErrors.isEmpty();
        return new TransferPlan(
                nextGeometry,
                ordinaryUpdates,
                morphUpdates,
                glueTransfers,
                convexityReport,
                admitted,
                admitted ? null : (blockingCode != null ? blockingCode : "TRANSFER_REJECTED"),
                blockingErrors,
                warnings);
    }

    private static List<Point2> interpolatePositions(
            final List<Point2> sourcePositions, final List<VertexProvenance> provenances) {
        final List<Point2> out = new ArrayList<>(provenances.size());
        for (final VertexProvenance prov : provenances) {
            out.add(prov.interpolate(sourcePositions));
        }
        return out;
    }

    private static boolean isDefaultCell(
            final List<ArtMeshAuthoringSnapshot.Axis> axes, final ArtMeshAuthoringSnapshot.Cell cell) {
        if (axes.isEmpty()) {
            return true;
        }
        final Map<String, Float> byGuid = new HashMap<>(cell.coordinates().size());
        for (final ArtMeshAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            byGuid.put(coord.parameterGuid(), coord.value());
        }
        for (final ArtMeshAuthoringSnapshot.Axis axis : axes) {
            final Float val = byGuid.get(axis.parameterGuid());
            if (val == null || Math.abs(val - axis.defaultValue()) > DEFAULT_COORD_EPS) {
                return false;
            }
        }
        return true;
    }

    private static void validateShapeConvexity(
            final String shapeKind,
            final String formGuid,
            final List<ArtMeshAuthoringSnapshot.Coordinate> coordinates,
            final String morphParameterGuid,
            final Float morphKeyValue,
            final List<Point2> positions,
            final List<Integer> indices,
            final List<ConvexityViolation> violations) {
        final int numTris = indices.size() / TRIANGLE_STRIDE;
        for (int t = 0; t < numTris; t++) {
            final Point2 a = positions.get(indices.get(t * TRIANGLE_STRIDE));
            final Point2 b = positions.get(indices.get(t * TRIANGLE_STRIDE + 1));
            final Point2 c = positions.get(indices.get(t * TRIANGLE_STRIDE + 2));
            final double area = HALF
                    * (((double) b.x() - a.x()) * ((double) c.y() - a.y())
                            - ((double) b.y() - a.y()) * ((double) c.x() - a.x()));
            if (!Double.isFinite(area) || area <= -MIN_TRIANGLE_AREA) {
                violations.add(new ConvexityViolation(
                        shapeKind,
                        formGuid,
                        coordinates,
                        morphParameterGuid,
                        morphKeyValue,
                        t,
                        area,
                        "INVERTED_TRIANGLE"));
                continue;
            }
            if (area <= MIN_TRIANGLE_AREA) {
                violations.add(new ConvexityViolation(
                        shapeKind,
                        formGuid,
                        coordinates,
                        morphParameterGuid,
                        morphKeyValue,
                        t,
                        area,
                        "DEGENERATE_AREA"));
                continue;
            }
            final double ab = edgeLength(a, b);
            final double bc = edgeLength(b, c);
            final double ca = edgeLength(c, a);
            if (ab <= MIN_EDGE_LENGTH || bc <= MIN_EDGE_LENGTH || ca <= MIN_EDGE_LENGTH) {
                violations.add(new ConvexityViolation(
                        shapeKind,
                        formGuid,
                        coordinates,
                        morphParameterGuid,
                        morphKeyValue,
                        t,
                        area,
                        "DEGENERATE_EDGE"));
            }
        }
    }

    private static double edgeLength(final Point2 a, final Point2 b) {
        return Math.hypot((double) b.x() - a.x(), (double) b.y() - a.y());
    }

    private record SplitInfo(int newVertexIndex, double tNormalized) {}

    private static final class BindingAccumulator {
        double sumWeightA;
        double sumWeightB;
        int count;

        void add(final float wA, final float wB) {
            sumWeightA += wA;
            sumWeightB += wB;
            count++;
        }

        GlueVertexBinding build(final int vA, final int vB) {
            final float avgA = clamp01Float((float) (sumWeightA / count));
            final float avgB = clamp01Float((float) (sumWeightB / count));
            return new GlueVertexBinding(vA, vB, avgA, avgB);
        }
    }

    private static List<GlueTransfer> migrateGlues(
            final List<GlueInput> glues,
            final List<VertexProvenance> provenances,
            final GlueMigrationPolicy policy,
            final List<String> blockingErrors,
            final List<String> warnings) {
        if (glues.isEmpty()) {
            return List.of();
        }
        // Reverse map: old vertex index -> new vertex index (Original + MergedCluster)
        final Map<Integer, Integer> oldToNew = new HashMap<>();
        // Edge splits: undirected edgeKey(lo, hi) -> list of (newVertexIndex, t along lo->hi)
        final Map<Long, List<SplitInfo>> edgeSplits = new HashMap<>();
        for (int newIdx = 0; newIdx < provenances.size(); newIdx++) {
            final VertexProvenance prov = provenances.get(newIdx);
            if (prov instanceof VertexProvenance.Original orig) {
                oldToNew.put(orig.sourceVertexIndex(), newIdx);
            } else if (prov instanceof VertexProvenance.MergedCluster cluster) {
                for (final int src : cluster.sourceVertexIndices()) {
                    oldToNew.put(src, newIdx);
                }
            } else if (prov instanceof VertexProvenance.EdgeLerp lerp) {
                final int u = lerp.startVertexIndex();
                final int v = lerp.endVertexIndex();
                final long key = LocalMeshTopologyKernel.edgeKey(u, v);
                final double tNorm = u <= v ? lerp.t() : (1.0 - lerp.t());
                edgeSplits.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new SplitInfo(newIdx, tNorm));
            }
        }

        final List<GlueTransfer> results = new ArrayList<>(glues.size());
        for (final GlueInput glue : glues) {
            final Map<Long, BindingAccumulator> mergedPairs = new LinkedHashMap<>();
            int remapped = 0;
            int dropped = 0;
            int lostSeam = 0;
            final Map<Integer, GlueVertexBinding> oldByTargetA = new HashMap<>();
            final Map<Integer, GlueVertexBinding> oldByTargetB = new HashMap<>();

            for (final GlueVertexBinding b : glue.bindings()) {
                if (glue.targetIsDrawableA()) {
                    oldByTargetA.putIfAbsent(b.vertexIndexA(), b);
                }
                if (glue.targetIsDrawableB()) {
                    oldByTargetB.putIfAbsent(b.vertexIndexB(), b);
                }
                final Integer nextA =
                        glue.targetIsDrawableA() ? oldToNew.get(b.vertexIndexA()) : Integer.valueOf(b.vertexIndexA());
                final Integer nextB =
                        glue.targetIsDrawableB() ? oldToNew.get(b.vertexIndexB()) : Integer.valueOf(b.vertexIndexB());
                if (nextA == null || nextB == null) {
                    dropped++;
                    lostSeam++;
                    continue;
                }
                remapped++;
                final long pairKey = pairKey(nextA, nextB);
                mergedPairs
                        .computeIfAbsent(pairKey, ignored -> new BindingAccumulator())
                        .add(b.weightA(), b.weightB());
            }

            // Synthesize interpolated bindings for split edges whose both endpoints were bound in this Glue
            int interpolated = 0;
            for (final Map.Entry<Long, List<SplitInfo>> entry : edgeSplits.entrySet()) {
                final int lo = LocalMeshTopologyKernel.edgeLo(entry.getKey());
                final int hi = LocalMeshTopologyKernel.edgeHi(entry.getKey());
                if (glue.targetIsDrawableA() && oldByTargetA.containsKey(lo) && oldByTargetA.containsKey(hi)) {
                    final GlueVertexBinding bLo = oldByTargetA.get(lo);
                    final GlueVertexBinding bHi = oldByTargetA.get(hi);
                    for (final SplitInfo split : entry.getValue()) {
                        final double t = split.tNormalized();
                        final float wA = clamp01Float((float) ((1.0 - t) * bLo.weightA() + t * bHi.weightA()));
                        final float wB = clamp01Float((float) ((1.0 - t) * bLo.weightB() + t * bHi.weightB()));
                        final int partnerB = t <= HALF ? bLo.vertexIndexB() : bHi.vertexIndexB();
                        final Integer resolvedB =
                                glue.targetIsDrawableB() ? oldToNew.get(partnerB) : Integer.valueOf(partnerB);
                        if (resolvedB != null) {
                            final long pairKey = pairKey(split.newVertexIndex(), resolvedB);
                            if (!mergedPairs.containsKey(pairKey)) {
                                mergedPairs
                                        .computeIfAbsent(pairKey, ignored -> new BindingAccumulator())
                                        .add(wA, wB);
                                interpolated++;
                            }
                        }
                    }
                }
                if (glue.targetIsDrawableB() && oldByTargetB.containsKey(lo) && oldByTargetB.containsKey(hi)) {
                    final GlueVertexBinding bLo = oldByTargetB.get(lo);
                    final GlueVertexBinding bHi = oldByTargetB.get(hi);
                    for (final SplitInfo split : entry.getValue()) {
                        final double t = split.tNormalized();
                        final float wA = clamp01Float((float) ((1.0 - t) * bLo.weightA() + t * bHi.weightA()));
                        final float wB = clamp01Float((float) ((1.0 - t) * bLo.weightB() + t * bHi.weightB()));
                        final int partnerA = t <= HALF ? bLo.vertexIndexA() : bHi.vertexIndexA();
                        final Integer resolvedA =
                                glue.targetIsDrawableA() ? oldToNew.get(partnerA) : Integer.valueOf(partnerA);
                        if (resolvedA != null) {
                            final long pairKey = pairKey(resolvedA, split.newVertexIndex());
                            if (!mergedPairs.containsKey(pairKey)) {
                                mergedPairs
                                        .computeIfAbsent(pairKey, ignored -> new BindingAccumulator())
                                        .add(wA, wB);
                                interpolated++;
                            }
                        }
                    }
                }
            }

            final List<GlueVertexBinding> nextBindings = new ArrayList<>(mergedPairs.size());
            for (final Map.Entry<Long, BindingAccumulator> entry : mergedPairs.entrySet()) {
                final int vA = (int) (entry.getKey() >>> 32);
                final int vB = (int) (long) entry.getKey();
                nextBindings.add(entry.getValue().build(vA, vB));
            }

            if (lostSeam > 0) {
                final String msg =
                        "Glue " + glue.glueId().value() + " lost " + lostSeam + " bound seam vertex reference(s)";
                if (policy == GlueMigrationPolicy.STRICT_REJECT_ON_SEAM_LOSS) {
                    blockingErrors.add(msg);
                } else {
                    warnings.add(msg);
                }
            }
            results.add(new GlueTransfer(glue.glueId(), nextBindings, remapped, interpolated, dropped, lostSeam));
        }
        return results;
    }

    private static long pairKey(final int vA, final int vB) {
        return (((long) vA) << 32) | (vB & 0xffffffffL);
    }

    private static float clamp01Float(final float value) {
        if (value < 0.0F) {
            return 0.0F;
        }
        if (value > 1.0F) {
            return 1.0F;
        }
        return value;
    }
}
