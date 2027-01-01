package dev.turboism.ui.filter;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.Objects;
import java.util.Optional;

/**
 * Node→source accessor profile for the deformer tree filter.
 *
 * <p>The generic tree-table node class exposes its parameter-controllable source through a
 * version-specific zero-argument accessor. The {@code ui-control-appearance} verification records
 * already pin that accessor for every reviewed release under the alias
 * {@code cubism.ui-control-appearance.part.node-source}, so the member name is read from the bound
 * record instead of a version map restated in the UI layer.</p>
 *
 * <p>Resolution fails closed: a plan without the alias, or whose accessor shape this code cannot
 * call, yields no profile and deformer filtering stays disabled.</p>
 */
record DeformerNodeSourceProfile(String cubismVersion, String alias, String ownerBinaryName, String accessorName) {

    /** Record alias that pins the deformer node→source accessor. */
    static final String ALIAS = "cubism.ui-control-appearance.part.node-source";

    /** Accessor shape this profile can invoke. */
    static final String ACCESSOR_DESCRIPTOR = "()Ljava/lang/Object;";

    DeformerNodeSourceProfile {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(ownerBinaryName, "ownerBinaryName");
        Objects.requireNonNull(accessorName, "accessorName");
    }

    /**
     * Resolves the profile from the bound control-appearance resolver.
     *
     * @param appearance the control-appearance resolver, or {@code null} when the slice is absent
     * @return the profile, or empty when the record pins no usable accessor
     */
    static Optional<DeformerNodeSourceProfile> forResolver(final VerifiedMemberResolver appearance) {
        if (appearance == null || !appearance.hasAlias(ALIAS)) {
            return Optional.empty();
        }
        final StaticSelector selector = appearance.verifiedSelector(ALIAS);
        if (!ACCESSOR_DESCRIPTOR.equals(selector.descriptor())) {
            return Optional.empty();
        }
        return Optional.of(new DeformerNodeSourceProfile(
                appearance.admittedCubismVersion(),
                ALIAS,
                selector.ownerInternalName().replace('/', '.'),
                selector.memberName()));
    }
}
