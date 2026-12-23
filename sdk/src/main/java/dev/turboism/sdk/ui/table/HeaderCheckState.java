package dev.turboism.sdk.ui.table;

/** Visual state of a tri-state checkbox rendered inside a native host table column header. */
public enum HeaderCheckState {
    /** No rows are checked. */
    UNSELECTED,
    /** Some, but not all, rows are checked. */
    INDETERMINATE,
    /** Every row is checked. */
    SELECTED,
    /** Header checkbox cannot be toggled because the table has no actionable rows. */
    DISABLED
}
