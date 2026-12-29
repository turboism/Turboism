package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * First-class 2D Rotation Deformer chain pose solving service providing chain topology validation,
 * parent-first FK chain posing ({@code WORLD}, {@code PARENT}, {@code LOCAL}), and analytical
 * 1-bone / 2-bone 2D IK solving with zero-Undo-pollution {@code DRY_RUN} preview and single-Undo
 * atomic {@code COMMIT} writes.
 */
@CubismEditor(from = "5.0.00")
public interface RotationChainPoseService {

    /**
     * Validates a rotation deformer chain's node existence, rotation-deformer kind, parent-child
     * continuity, cycle freedom (aligned with {@link DeformerHierarchyIssue.IssueKind#PARENT_CYCLE}),
     * and lock state without mutating the model.
     *
     * @param chainDeformerIds ordered parent-to-child list of deformer IDs forming the chain
     * @return immutable chain validation result with structured diagnostic issues
     */
    @CubismEditor(from = "5.0.00")
    ChainValidationResult validateChain(List<DeformerId> chainDeformerIds);

    /**
     * Solves and optionally commits a parent-first FK chain pose in {@link CoordinateSpace#WORLD},
     * {@link CoordinateSpace#PARENT}, or {@link CoordinateSpace#LOCAL} space.
     *
     * @param request validated FK chain pose request
     * @return immutable pose solve result containing per-node solved angles, world pivots, and status
     */
    @CubismEditor(from = "5.0.00")
    PoseSolveResult solveFk(FkPoseRequest request);

    /**
     * Solves and optionally commits a 1-bone or 2-bone analytical 2D IK pose toward a canvas-space
     * target point.
     *
     * @param request validated IK chain pose request
     * @return immutable pose solve result containing per-node solved angles, effector residual, and status
     */
    @CubismEditor(from = "5.0.00")
    PoseSolveResult solveIk(IkPoseRequest request);

    /**
     * Creates a rotation chain pose service bound to an explicit {@link CubismModel} and
     * {@link AuthoringTransactionService}.
     *
     * @param model active Cubism model
     * @param transactions authoring transaction service used for dry-run preview and single-Undo commits
     * @return rotation chain pose service backed by {@code model} and {@code transactions}
     */
    @CubismEditor(from = "5.0.00")
    static RotationChainPoseService forModel(final CubismModel model, final AuthoringTransactionService transactions) {
        return forModel(model, transactions, ModelHierarchyQueryService.unavailable());
    }

    /**
     * Creates a rotation chain pose service bound to an explicit {@link CubismModel},
     * {@link AuthoringTransactionService}, and optional {@link ModelHierarchyQueryService}.
     *
     * @param model active Cubism model
     * @param transactions authoring transaction service used for dry-run preview and single-Undo commits
     * @param hierarchyQuery optional hierarchy query service for cross-checking model tree topology
     * @return rotation chain pose service backed by the supplied services
     */
    @CubismEditor(from = "5.0.00")
    static RotationChainPoseService forModel(
            final CubismModel model,
            final AuthoringTransactionService transactions,
            final ModelHierarchyQueryService hierarchyQuery) {
        return new RotationChainPoseSolver(model, transactions, hierarchyQuery);
    }

    /**
     * Returns the fail-closed unavailable sentinel implementation.
     *
     * @return shared unavailable service instance
     */
    @CubismEditor(from = "5.0.00")
    static RotationChainPoseService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Coordinate space used to interpret FK target angles. */
    @CubismEditor(from = "5.0.00")
    enum CoordinateSpace {
        /** Absolute canvas/world orientation angle in degrees (0 deg along +X, positive CCW). */
        WORLD,
        /** Orientation angle relative to the direct parent deformer frame (includes {@code baseAngle}). */
        PARENT,
        /** Direct local {@link RotationDeformerForm#angle()} value in degrees. */
        LOCAL
    }

    /** Execution mode controlling dry-run rollback vs atomic commit behavior. */
    @CubismEditor(from = "5.0.00")
    enum ExecutionMode {
        /** Evaluates analytically in memory without mutating host state or touching Undo history. */
        DRY_RUN,
        /** Commits all node writes inside a single native Undo group via {@link AuthoringTransactionService#execute}. */
        COMMIT,
        /** Executes directly inside an already-active ambient authoring transaction. */
        JOIN_TRANSACTION
    }

    /** Target storage plane for rotation form updates. */
    @CubismEditor(from = "5.0.00")
    enum WriteTargetKind {
        /** Writes to each deformer's active evaluated form via {@link RotationDeformer#replaceForm}. */
        CURRENT_POSE,
        /** Writes to a specific stored parameter grid keyform via {@link RotationDeformer#setOrdinaryKeyformForms}. */
        ORDINARY_KEYFORM
    }

    /** Structured diagnostic codes emitted during chain validation or pre-write safety checks. */
    @CubismEditor(from = "5.0.00")
    enum IssueCode {
        /** Chain deformer list is empty. */
        EMPTY_CHAIN,
        /** The same deformer ID appears more than once in the chain. */
        DUPLICATE_NODE,
        /** A referenced deformer ID does not exist in the active model. */
        NODE_NOT_FOUND,
        /** A referenced deformer is not a {@link RotationDeformer}. */
        NOT_ROTATION_DEFORMER,
        /** Consecutive nodes in the chain do not satisfy a parent-child relationship. */
        BROKEN_PARENT_LINK,
        /** A deformer in the chain or its ancestor path references a missing parent deformer. */
        MISSING_PARENT,
        /** A deformer parent chain forms a cycle (aligned with {@link DeformerHierarchyIssue.IssueKind#PARENT_CYCLE}). */
        PARENT_CYCLE,
        /** Target rotation deformer is directly locked. */
        NODE_LOCKED,
        /** Target rotation deformer is effectively locked via a locked ancestor. */
        ANCESTOR_LOCKED,
        /** Target keyform is the default keyform while {@code defaultKeyformLocked} is enabled. */
        DEFAULT_KEYFORM_LOCKED,
        /** Requested ordinary parameter grid keyform coordinate cell was not found. */
        KEYFORM_NOT_FOUND,
        /** IK chain length is outside the supported 1-bone or 2-bone range. */
        UNSUPPORTED_CHAIN_LENGTH,
        /** 2-bone IK requires either an explicit {@code effectorDeformerId} or non-zero {@code effectorLocalOffset}. */
        MISSING_EFFECTOR
    }

    /** Terminal execution status for a rotation chain pose solve operation. */
    @CubismEditor(from = "5.0.00")
    enum Status {
        /** Dry-run preview succeeded analytically in memory with zero host mutations and zero Undo pollution. */
        SOLVED_DRY_RUN,
        /** Pose was solved and atomically committed. */
        APPLIED,
        /** Pre-write topology, lock, or target validation failed before any host mutation. */
        VALIDATION_FAILED,
        /** Authoring snapshot compare-and-set failed before commit. */
        STALE_SNAPSHOT,
        /** Underlying authoring transaction failed or rolled back. */
        TRANSACTION_FAILED,
        /** Rotation chain pose service or required host backend is unavailable. */
        UNAVAILABLE
    }

    /**
     * One structured validation issue detected on a rotation chain.
     *
     * @param code structured issue category
     * @param deformerId optional deformer ID where the issue was detected
     * @param relatedDeformerId optional related parent or conflicting deformer ID
     * @param detail human-readable diagnostic detail
     */
    @CubismEditor(from = "5.0.00")
    record ValidationIssue(
            IssueCode code, Optional<DeformerId> deformerId, Optional<DeformerId> relatedDeformerId, String detail) {

        /**
         * Creates a new {@code ValidationIssue} instance.
         *
         * @param code structured issue category
         * @param deformerId optional deformer ID where the issue was detected
         * @param relatedDeformerId optional related parent or conflicting deformer ID
         * @param detail human-readable diagnostic detail
         */
        public ValidationIssue {
            Objects.requireNonNull(code, "code");
            deformerId = Objects.requireNonNull(deformerId, "deformerId");
            relatedDeformerId = Objects.requireNonNull(relatedDeformerId, "relatedDeformerId");
            detail = ModelContracts.requireText(detail, "detail");
        }
    }

    /**
     * Result of validating a rotation deformer chain.
     *
     * @param valid {@code true} when the chain passed all topology and safety checks
     * @param orderedChain validated parent-to-child deformer IDs (empty when invalid)
     * @param issues immutable list of detected validation issues
     */
    @CubismEditor(from = "5.0.00")
    record ChainValidationResult(boolean valid, List<DeformerId> orderedChain, List<ValidationIssue> issues) {

        /**
         * Creates a new {@code ChainValidationResult} instance.
         *
         * @param valid {@code true} when the chain passed all topology and safety checks
         * @param orderedChain validated parent-to-child deformer IDs
         * @param issues immutable list of detected validation issues
         */
        public ChainValidationResult {
            orderedChain = List.copyOf(Objects.requireNonNull(orderedChain, "orderedChain"));
            issues = List.copyOf(Objects.requireNonNull(issues, "issues"));
        }
    }

    /**
     * One target orientation specification for a node in an FK chain solve.
     *
     * @param deformerId target rotation deformer ID (must belong to the chain)
     * @param space coordinate space in which {@code angleDegrees} is expressed
     * @param angleDegrees finite target angle in degrees
     */
    @CubismEditor(from = "5.0.00")
    record FkNodeTarget(DeformerId deformerId, CoordinateSpace space, float angleDegrees) {

        /**
         * Creates a new {@code FkNodeTarget} instance.
         *
         * @param deformerId target rotation deformer ID
         * @param space coordinate space in which {@code angleDegrees} is expressed
         * @param angleDegrees finite target angle in degrees
         */
        public FkNodeTarget {
            Objects.requireNonNull(deformerId, "deformerId");
            Objects.requireNonNull(space, "space");
            ModelContracts.requireFinite(angleDegrees, "angleDegrees");
        }
    }

    /**
     * One parameter axis coordinate used to address a stored ordinary keyform cell.
     *
     * @param parameterGuid parameter GUID or parameter ID matching the deformer's bound axis
     * @param value finite parameter key value
     */
    @CubismEditor(from = "5.0.00")
    record ParameterCoordinate(String parameterGuid, float value) {

        /**
         * Creates a new {@code ParameterCoordinate} instance.
         *
         * @param parameterGuid parameter GUID or parameter ID
         * @param value finite parameter key value
         */
        public ParameterCoordinate {
            parameterGuid = ModelContracts.requireText(parameterGuid, "parameterGuid");
            ModelContracts.requireFinite(value, "value");
        }
    }

    /**
     * Immutable request for parent-first FK chain posing.
     *
     * @param chainDeformerIds ordered parent-to-child rotation deformer IDs
     * @param targets per-node FK orientation targets (each must reference a node in {@code chainDeformerIds})
     * @param executionMode dry-run preview, atomic commit, or join ambient transaction
     * @param writeTargetKind active current pose or stored ordinary keyform grid cell
     * @param keyformCoordinates parameter grid coordinates used when {@code writeTargetKind} is
     *     {@link WriteTargetKind#ORDINARY_KEYFORM}
     * @param transactionLabel human-readable native Undo group label
     */
    @CubismEditor(from = "5.0.00")
    record FkPoseRequest(
            List<DeformerId> chainDeformerIds,
            List<FkNodeTarget> targets,
            ExecutionMode executionMode,
            WriteTargetKind writeTargetKind,
            List<ParameterCoordinate> keyformCoordinates,
            String transactionLabel) {

        /**
         * Creates a new {@code FkPoseRequest} instance.
         *
         * @param chainDeformerIds ordered parent-to-child rotation deformer IDs
         * @param targets per-node FK orientation targets
         * @param executionMode dry-run preview, atomic commit, or join ambient transaction
         * @param writeTargetKind active current pose or stored ordinary keyform grid cell
         * @param keyformCoordinates parameter grid coordinates for ordinary keyform writes
         * @param transactionLabel human-readable native Undo group label
         */
        public FkPoseRequest {
            chainDeformerIds = List.copyOf(Objects.requireNonNull(chainDeformerIds, "chainDeformerIds"));
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            Objects.requireNonNull(executionMode, "executionMode");
            Objects.requireNonNull(writeTargetKind, "writeTargetKind");
            keyformCoordinates = List.copyOf(Objects.requireNonNull(keyformCoordinates, "keyformCoordinates"));
            transactionLabel = ModelContracts.requireText(transactionLabel, "transactionLabel");
        }
    }

    /**
     * Immutable request for 1-bone or 2-bone analytical 2D IK solving.
     *
     * @param chainDeformerIds 1 or 2 ordered parent-to-child rotation deformer IDs
     * @param targetCanvas desired end-effector target coordinate in Cubism canvas/world space
     * @param effectorDeformerId optional child deformer whose local origin defines the end-effector offset
     * @param effectorLocalOffset optional explicit end-effector offset in the last bone's local space
     * @param bendPositive optional explicit bend direction ({@code true} positive/CCW, {@code false} negative/CW);
     *     when empty, automatically inferred from the chain's current bend
     * @param softness non-negative softness damping distance in parent-local units (0 disables softness)
     * @param stretch whether to allow uniform bone stretching when the target exceeds maximum reach
     * @param compress whether to allow uniform bone compression when the target is inside minimum reach
     * @param mix blend factor in {@code [0.0, 1.0]} between the current pose and the solved IK pose
     * @param executionMode dry-run preview, atomic commit, or join ambient transaction
     * @param writeTargetKind active current pose or stored ordinary keyform grid cell
     * @param keyformCoordinates parameter grid coordinates used when {@code writeTargetKind} is
     *     {@link WriteTargetKind#ORDINARY_KEYFORM}
     * @param transactionLabel human-readable native Undo group label
     */
    @CubismEditor(from = "5.0.00")
    record IkPoseRequest(
            List<DeformerId> chainDeformerIds,
            Point2 targetCanvas,
            Optional<DeformerId> effectorDeformerId,
            Optional<Point2> effectorLocalOffset,
            Optional<Boolean> bendPositive,
            float softness,
            boolean stretch,
            boolean compress,
            float mix,
            ExecutionMode executionMode,
            WriteTargetKind writeTargetKind,
            List<ParameterCoordinate> keyformCoordinates,
            String transactionLabel) {

        /**
         * Creates a new {@code IkPoseRequest} instance.
         *
         * @param chainDeformerIds 1 or 2 ordered parent-to-child rotation deformer IDs
         * @param targetCanvas desired end-effector target coordinate in Cubism canvas/world space
         * @param effectorDeformerId optional child deformer defining the end-effector offset
         * @param effectorLocalOffset optional explicit end-effector offset in the last bone's local space
         * @param bendPositive optional explicit bend direction
         * @param softness non-negative softness damping distance
         * @param stretch whether to allow uniform bone stretching beyond maximum reach
         * @param compress whether to allow uniform bone compression inside minimum reach
         * @param mix blend factor in {@code [0.0, 1.0]}
         * @param executionMode dry-run preview, atomic commit, or join ambient transaction
         * @param writeTargetKind active current pose or stored ordinary keyform grid cell
         * @param keyformCoordinates parameter grid coordinates for ordinary keyform writes
         * @param transactionLabel human-readable native Undo group label
         */
        public IkPoseRequest {
            chainDeformerIds = List.copyOf(Objects.requireNonNull(chainDeformerIds, "chainDeformerIds"));
            Objects.requireNonNull(targetCanvas, "targetCanvas");
            effectorDeformerId = Objects.requireNonNull(effectorDeformerId, "effectorDeformerId");
            effectorLocalOffset = Objects.requireNonNull(effectorLocalOffset, "effectorLocalOffset");
            bendPositive = Objects.requireNonNull(bendPositive, "bendPositive");
            ModelContracts.requireFinite(softness, "softness");
            if (softness < 0.0f) {
                throw new IllegalArgumentException("softness must be non-negative");
            }
            ModelContracts.requireFinite(mix, "mix");
            if (mix < 0.0f || mix > 1.0f) {
                throw new IllegalArgumentException("mix must be within [0.0, 1.0]");
            }
            Objects.requireNonNull(executionMode, "executionMode");
            Objects.requireNonNull(writeTargetKind, "writeTargetKind");
            keyformCoordinates = List.copyOf(Objects.requireNonNull(keyformCoordinates, "keyformCoordinates"));
            transactionLabel = ModelContracts.requireText(transactionLabel, "transactionLabel");
        }
    }

    /**
     * Solved pose output for one rotation deformer node in the chain.
     *
     * @param deformerId rotation deformer ID
     * @param previousAngleDegrees local form angle in degrees before solving
     * @param solvedAngleDegrees solved local form angle in degrees
     * @param previousScale local form scale before solving
     * @param solvedScale solved local form scale
     * @param solvedForm full solved {@link RotationDeformerForm}
     * @param worldPivot evaluated world/canvas pivot coordinate after solving
     * @param worldAngleDegrees evaluated world/canvas orientation angle in degrees after solving
     */
    @CubismEditor(from = "5.0.00")
    record SolvedNodePose(
            DeformerId deformerId,
            float previousAngleDegrees,
            float solvedAngleDegrees,
            float previousScale,
            float solvedScale,
            RotationDeformerForm solvedForm,
            Point2 worldPivot,
            float worldAngleDegrees) {

        /**
         * Creates a new {@code SolvedNodePose} instance.
         *
         * @param deformerId rotation deformer ID
         * @param previousAngleDegrees local form angle in degrees before solving
         * @param solvedAngleDegrees solved local form angle in degrees
         * @param previousScale local form scale before solving
         * @param solvedScale solved local form scale
         * @param solvedForm full solved {@link RotationDeformerForm}
         * @param worldPivot evaluated world/canvas pivot coordinate after solving
         * @param worldAngleDegrees evaluated world/canvas orientation angle in degrees after solving
         */
        public SolvedNodePose {
            Objects.requireNonNull(deformerId, "deformerId");
            ModelContracts.requireFinite(previousAngleDegrees, "previousAngleDegrees");
            ModelContracts.requireFinite(solvedAngleDegrees, "solvedAngleDegrees");
            ModelContracts.requireFinite(previousScale, "previousScale");
            ModelContracts.requireFinite(solvedScale, "solvedScale");
            Objects.requireNonNull(solvedForm, "solvedForm");
            Objects.requireNonNull(worldPivot, "worldPivot");
            ModelContracts.requireFinite(worldAngleDegrees, "worldAngleDegrees");
        }
    }

    /**
     * Immutable result of an FK or IK rotation chain pose solve.
     *
     * @param status terminal status
     * @param applied {@code true} when mutations were committed to the model
     * @param validation chain validation report
     * @param nodes per-node solved poses in parent-to-child order
     * @param solvedEffectorCanvas evaluated canvas-space end-effector coordinate (present for IK)
     * @param effectorResidualPx Euclidean distance in canvas pixels between solved effector and IK target (0 for FK)
     * @param clamped {@code true} when the IK target was clamped to reachable bounds
     * @param stretched {@code true} when bone stretching was applied
     * @param compressed {@code true} when bone compression was applied
     * @param degenerate {@code true} when a degenerate configuration (zero bone length or coincident target) was encountered
     * @param resolvedBendPositive resolved bend direction used for 2-bone IK
     * @param detail human-readable diagnostic summary
     */
    @CubismEditor(from = "5.0.00")
    record PoseSolveResult(
            Status status,
            boolean applied,
            ChainValidationResult validation,
            List<SolvedNodePose> nodes,
            Optional<Point2> solvedEffectorCanvas,
            double effectorResidualPx,
            boolean clamped,
            boolean stretched,
            boolean compressed,
            boolean degenerate,
            Optional<Boolean> resolvedBendPositive,
            String detail) {

        /**
         * Creates a new {@code PoseSolveResult} instance.
         *
         * @param status terminal status
         * @param applied {@code true} when mutations were committed to the model
         * @param validation chain validation report
         * @param nodes per-node solved poses in parent-to-child order
         * @param solvedEffectorCanvas evaluated canvas-space end-effector coordinate
         * @param effectorResidualPx Euclidean distance in canvas pixels between solved effector and IK target
         * @param clamped {@code true} when the IK target was clamped to reachable bounds
         * @param stretched {@code true} when bone stretching was applied
         * @param compressed {@code true} when bone compression was applied
         * @param degenerate {@code true} when a degenerate configuration was encountered
         * @param resolvedBendPositive resolved bend direction used for 2-bone IK
         * @param detail human-readable diagnostic summary
         */
        public PoseSolveResult {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(validation, "validation");
            nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
            solvedEffectorCanvas = Objects.requireNonNull(solvedEffectorCanvas, "solvedEffectorCanvas");
            if (!Double.isFinite(effectorResidualPx) || effectorResidualPx < 0.0) {
                throw new IllegalArgumentException("effectorResidualPx must be finite and non-negative");
            }
            resolvedBendPositive = Objects.requireNonNull(resolvedBendPositive, "resolvedBendPositive");
            detail = ModelContracts.requireText(detail, "detail");
        }
    }

    /** Fail-closed sentinel returned by {@link #unavailable()}. */
    enum Unavailable implements RotationChainPoseService {
        /** Shared unavailable instance. */
        INSTANCE;

        @Override
        public ChainValidationResult validateChain(final List<DeformerId> chainDeformerIds) {
            Objects.requireNonNull(chainDeformerIds, "chainDeformerIds");
            return new ChainValidationResult(
                    false,
                    List.of(),
                    List.of(new ValidationIssue(
                            IssueCode.NODE_NOT_FOUND,
                            Optional.empty(),
                            Optional.empty(),
                            "RotationChainPoseService is unavailable")));
        }

        @Override
        public PoseSolveResult solveFk(final FkPoseRequest request) {
            Objects.requireNonNull(request, "request");
            return unavailableResult();
        }

        @Override
        public PoseSolveResult solveIk(final IkPoseRequest request) {
            Objects.requireNonNull(request, "request");
            return unavailableResult();
        }

        private static PoseSolveResult unavailableResult() {
            return new PoseSolveResult(
                    Status.UNAVAILABLE,
                    false,
                    new ChainValidationResult(false, List.of(), List.of()),
                    List.of(),
                    Optional.empty(),
                    0.0,
                    false,
                    false,
                    false,
                    false,
                    Optional.empty(),
                    "RotationChainPoseService is unavailable");
        }
    }
}
