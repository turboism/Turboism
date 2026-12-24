package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Map;
import java.util.Objects;

/**
 * Read-only observations of stored ordinary writer infrastructure, not a write authorization.
 * Form restrictions, current edit state, CAS, payload limits and transaction admission must
 * still be checked at the actual write boundary. No setter or transaction is used to probe.
 * Unknown preserves compatibility with runtimes that do not implement this observation.
 *
 * @param hostVersion the host version
 * @param reviewedHost the reviewed host
 * @param writerSelectors the writer selectors
 * @param historySelectors the history selectors
 * @param transactionCoordinator the transaction coordinator
 * @param writePermission the write permission
 * @param operationSelectors the operation selectors
 */
@CubismEditor
public record OrdinaryKeyformWriteSupport(
        String hostVersion,
        Check reviewedHost,
        Check writerSelectors,
        Check historySelectors,
        Check transactionCoordinator,
        Check writePermission,
        Map<Operation, Check> operationSelectors) {
    /** Closed operation identities. Missing entries mean UNKNOWN, not unavailable or admitted. */
    public enum Operation {
        /** Art mesh positions option. */
        ART_MESH_POSITIONS,
        /** Art mesh draw orders option. */
        ART_MESH_DRAW_ORDERS,
        /** Art mesh values option. */
        ART_MESH_VALUES,
        /** Art mesh values with opacity option. */
        ART_MESH_VALUES_WITH_OPACITY,
        /** Warp control points option. */
        WARP_CONTROL_POINTS,
        /** Warp values option. */
        WARP_VALUES,
        /** Warp values with opacity option. */
        WARP_VALUES_WITH_OPACITY,
        /** Rotation forms option. */
        ROTATION_FORMS,
        /** Rotation values option. */
        ROTATION_VALUES,
        /** Rotation values with opacity option. */
        ROTATION_VALUES_WITH_OPACITY,
        /** Sparse ordinary ArtPath keyform control-point and draw-order batch writes. */
        ART_PATH_VALUES,
        /** Sparse ordinary ArtPath keyform control-point, draw-order, and opacity batch writes. */
        ART_PATH_VALUES_WITH_OPACITY,
        /** Art mesh values with stored multiply/screen colors option. */
        ART_MESH_VALUES_WITH_COLORS,
        /** Warp values with stored multiply/screen colors option. */
        WARP_VALUES_WITH_COLORS,
        /** Rotation values with stored multiply/screen colors option. */
        ROTATION_VALUES_WITH_COLORS,
        /** Sparse ordinary ArtPath keyform writes including stored multiply/screen colors. */
        ART_PATH_VALUES_WITH_COLORS,
        /** Sparse ordinary Glue keyform intensity batch writes. */
        GLUE_VALUES
    }

    /**
     * Compatibility constructor for providers without per-operation selector observations.
     *
     * @param hostVersion the host version
     * @param reviewedHost the reviewed host
     * @param writerSelectors the writer selectors
     * @param historySelectors the history selectors
     * @param transactionCoordinator the transaction coordinator
     * @param writePermission the write permission
     */
    public OrdinaryKeyformWriteSupport(
            String hostVersion,
            Check reviewedHost,
            Check writerSelectors,
            Check historySelectors,
            Check transactionCoordinator,
            Check writePermission) {
        this(
                hostVersion,
                reviewedHost,
                writerSelectors,
                historySelectors,
                transactionCoordinator,
                writePermission,
                Map.of());
    }

    /** Presence of an observed writer prerequisite; not authorization to write. */
    public enum Check {
        /** Unknown option. */
        UNKNOWN,
        /** Present option. */
        PRESENT,
        /** Absent option. */
        ABSENT
    }

    /**
     * Creates a new {@code OrdinaryKeyformWriteSupport} instance.
     *
     * @param hostVersion the host version
     * @param reviewedHost the reviewed host
     * @param writerSelectors the writer selectors
     * @param historySelectors the history selectors
     * @param transactionCoordinator the transaction coordinator
     * @param writePermission the write permission
     * @param operationSelectors the operation selectors
     */
    public OrdinaryKeyformWriteSupport {
        Objects.requireNonNull(hostVersion);
        Objects.requireNonNull(reviewedHost);
        Objects.requireNonNull(writerSelectors);
        Objects.requireNonNull(historySelectors);
        Objects.requireNonNull(transactionCoordinator);
        Objects.requireNonNull(writePermission);
        operationSelectors = Map.copyOf(operationSelectors);
    }

    /**
     * Returns UNKNOWN observations without claiming writer availability.
     *
     * @return the unknown
     */
    public static OrdinaryKeyformWriteSupport unknown() {
        return new OrdinaryKeyformWriteSupport(
                "", Check.UNKNOWN, Check.UNKNOWN, Check.UNKNOWN, Check.UNKNOWN, Check.UNKNOWN);
    }

    /**
     * A selector observation only; all other write guards still apply.
     *
     * @param operation the operation
     * @return the selectors for
     */
    public Check selectorsFor(Operation operation) {
        return operationSelectors.getOrDefault(Objects.requireNonNull(operation), Check.UNKNOWN);
    }

    /**
     * Returns a copy with the supplied permission observation; other guards remain unchanged.
     *
     * @param permission the permission
     * @return the resulting {@code OrdinaryKeyformWriteSupport}
     */
    public OrdinaryKeyformWriteSupport withWritePermission(Check permission) {
        return new OrdinaryKeyformWriteSupport(
                hostVersion,
                reviewedHost,
                writerSelectors,
                historySelectors,
                transactionCoordinator,
                permission,
                operationSelectors);
    }
}
