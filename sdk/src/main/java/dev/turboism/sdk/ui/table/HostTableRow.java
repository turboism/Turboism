package dev.turboism.sdk.ui.table;

import java.util.Objects;

/**
 * Immutable snapshot of one row in an observed native host table.
 *
 * @param id the stable row identifier, never {@code null}
 * @param enabled whether the row is currently enabled
 */
public record HostTableRow(String id, boolean enabled) {
    /**
     * Validates non-null row identity.
     *
     * @param id the stable row identifier, never {@code null}
     * @param enabled whether the row is currently enabled
     */
    public HostTableRow {
        Objects.requireNonNull(id, "id");
    }
}
