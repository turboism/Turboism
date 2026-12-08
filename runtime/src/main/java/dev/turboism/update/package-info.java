/**
 * Framework self-update protocol, receipt verification, staging, and rollback engine.
 *
 * <p><strong>Maintenance red line:</strong> this package is part of the frozen self-update core.
 * Do not apply drive-by refactors here, do not break backward compatibility for persisted update
 * state or receipts, and document compatibility, rollback behavior, and verification evidence in
 * any PR touching this package. See {@code docs/architecture/ARCHITECTURE_GOVERNANCE.md}
 * (Self-update maintenance red line).
 */
package dev.turboism.update;
