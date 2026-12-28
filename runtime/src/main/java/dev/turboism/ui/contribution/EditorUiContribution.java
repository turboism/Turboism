package dev.turboism.ui.contribution;

import java.util.Objects;

/**
 * Runtime-normalized persistent contribution and its deterministic order.
 *
 * @param <T> the element or value type
 * @param identity the identity
 * @param order the order
 * @param descriptor the descriptor
 */
public record EditorUiContribution<T>(EditorUiContributionIdentity identity, int order, T descriptor) {
    /**
     * Creates a new {@code EditorUiContribution} instance.
     *
     * @param identity the identity
     * @param order the order
     * @param descriptor the descriptor
     */
    public EditorUiContribution {
        identity = Objects.requireNonNull(identity, "identity");
        descriptor = Objects.requireNonNull(descriptor, "descriptor");
    }
}
