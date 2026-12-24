package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Outcome of one {@link ProtectedExportPlanner} run: an {@link Admitted} plan the runtime
 * still has to verify against its own census, or a {@link Rejected} bounded reason key.
 *
 * <p>A result never authorizes work. {@code Rejected} is the fail-closed answer for a
 * census the planner cannot rewrite deterministically; the runtime reports the key and
 * refuses the export.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ProtectedExportPlanResult {

    /**
     * The planner's complete plan; the runtime verifies it entry by entry before use.
     *
     * @param plan the plan
     */
    @CubismEditor(from = "5.0.00")
    record Admitted(ProtectedExportPlan plan) implements ProtectedExportPlanResult {
        /**
         * Creates a new {@code Admitted} instance.
         *
         * @param plan the plan
         */
        public Admitted {
            plan = Objects.requireNonNull(plan, "plan");
        }
    }

    /**
     * The planner refused the census; {@code reasonKey} is a bounded message key.
     *
     * @param reasonKey the reason key
     */
    @CubismEditor(from = "5.0.00")
    record Rejected(String reasonKey) implements ProtectedExportPlanResult {
        /**
         * Creates a new {@code Rejected} instance.
         *
         * @param reasonKey the reason key
         */
        public Rejected {
            reasonKey = ExportContracts.requireReasonKey(reasonKey);
        }
    }
}
