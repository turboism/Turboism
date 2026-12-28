package dev.turboism.plugin.parameterbatchtransfer.domain;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;

/**
 * One dialog row: a bound source snapshot, the chosen target parameter,
 * and whether the binding is inverted (in place when the target is the source).
 *
 * @param snapshot the snapshot
 * @param target the target
 * @param invert whether invert is enabled
 */
public record BatchTransferRow(BoundParameterSnapshot snapshot, ParameterId target, boolean invert) {
    /**
     * Creates a new {@code BatchTransferRow} instance.
     *
     * @param snapshot the snapshot
     * @param target the target
     * @param invert whether invert is enabled
     */
    public BatchTransferRow {
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
        target = Objects.requireNonNull(target, "target");
    }

    /**
     * Default row: target stays the source parameter (a no-op until changed).
     *
     * @param snapshot the snapshot
     * @return the keep
     */
    public static BatchTransferRow keep(final BoundParameterSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return new BatchTransferRow(snapshot, snapshot.parameterId(), false);
    }
}
