package dev.turboism.sdk.ui.table;

import java.util.Objects;

/** Immutable snapshot of one row in an observed native host table. */
public record HostTableRow(String id, boolean enabled) {
    public HostTableRow {
        Objects.requireNonNull(id, "id");
    }
}
