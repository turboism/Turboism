package dev.turboism.bootstrap.weave;

import java.util.List;

/**
 * The whole variation surface of a verified hook: how its targets are built and the assertions beyond
 * the per-target match count.
 *
 * @param targets target factory; called once per install attempt with the bound contract and the
 *     reference-byte source. Its order is the registration order and therefore load-bearing
 * @param postCheck the hook-specific assertion after retransformation, {@link PostCheck#NONE} when the
 *     per-target match count is the whole proof
 * @param parallelPrepare whether {@code targets.create} is read-only and safe to run concurrently
 *     before serial bridge publication and transformer registration
 * @param <T> the target/profile type the hook installs with
 */
public record WeavePlan<T>(Targets<T> targets, PostCheck postCheck, boolean parallelPrepare) {

    /**
     * Builds a weave plan on the safe serial preparation path.
     *
     * @param targets target factory
     * @param postCheck post-retransformation proof check
     */
    public WeavePlan(final Targets<T> targets, final PostCheck postCheck) {
        this(targets, postCheck, false);
    }

    /**
     * Builds a weave plan whose target factory has been audited to be read-only with no cross-hook
     * side-effect dependencies, opting it into concurrent target preparation before serial bridge
     * publication and transformer registration.
     *
     * @param targets read-only target factory
     * @param postCheck post-retransformation proof check
     * @param <T> the target/profile type the hook installs with
     * @return a weave plan opted into concurrent target preparation
     */
    public static <T> WeavePlan<T> parallelPrepare(final Targets<T> targets, final PostCheck postCheck) {
        return new WeavePlan<>(targets, postCheck, true);
    }

    /**
     * Builds the hook's targets, in registration order.
     *
     * @param <T> the target/profile type the hook installs with
     */
    @FunctionalInterface
    public interface Targets<T> {

        /**
         * @param contract the contract the routine bound for this artifact
         * @param source reference bytes and attestation for this install attempt
         * @return the targets to register, in registration order
         * @throws Exception when a transformer cannot be built from the reference bytes
         */
        public List<WeaveTarget> create(T contract, WeaveSource source) throws Exception;
    }

    /** A hook-specific assertion that runs after the retransformation. */
    @FunctionalInterface
    public interface PostCheck {

        /** Satisfied: the per-target match and failure checks are the whole proof. */
        PostCheck NONE = targets -> null;

        /**
         * @param targets the targets in registration order
         * @return {@code null} when satisfied, otherwise the failure detail
         */
        public String unsatisfied(List<WeaveTarget> targets);
    }
}
