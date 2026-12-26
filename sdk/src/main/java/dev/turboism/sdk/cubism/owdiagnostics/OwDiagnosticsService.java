package dev.turboism.sdk.cubism.owdiagnostics;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Exposes on-demand Cubism Original Workflow ({@code OWViewer}) model statistics and render order
 * diagnostics across reviewed Cubism Editor versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>All reads are strictly on-demand snapshots with zero background polling or UI timers.
 * Model statistics are available across all reviewed releases ({@code 5.0.00} through
 * {@code 5.3.05}), while offscreen depth and render order snapshots are available on Cubism
 * {@code 5.3.00} through {@code 5.3.05} and return explicit capability degradation on earlier
 * releases. All operations fail closed with {@link IllegalStateException} when {@code OWViewer}
 * is closed or no OW project/model is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwDiagnosticsService {

    /**
     * Queries host capability support for model statistics and render order diagnostics on the
     * active Cubism Editor version.
     *
     * @return immutable capability snapshot
     */
    DiagnosticsCapabilities capabilities();

    /**
     * Reads an on-demand model statistics snapshot from the active OWViewer model, including
     * formatted statistics text from {@code OWStatisticsSelectionWidget#getStatistics()} when
     * available and structured counts from the live Cubism Core model.
     *
     * @return immutable model statistics snapshot
     */
    ModelStatisticsSnapshot readStatistics();

    /**
     * Reads an on-demand structured render order snapshot ({@code 5.3.00} through {@code 5.3.05})
     * directly from the active {@code OWData_ModelSDK} without starting any UI refresh loop. On
     * releases earlier than {@code 5.3.00}, returns an explicit unsupported snapshot
     * ({@code supported == false}) without crashing.
     *
     * @return immutable render order snapshot
     */
    RenderOrderSnapshot readRenderOrder();

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwDiagnosticsService unavailable() {
        return UnavailableOwDiagnosticsService.INSTANCE;
    }

    /**
     * Capability flags for OWViewer rendering diagnostics on the active host version.
     *
     * @param statisticsSupported whether model statistics reading is supported
     * @param offscreenDepthSupported whether offscreen rendering depth inspection is supported ({@code 5.3.00+})
     * @param renderOrderSupported whether structured render order snapshots are supported ({@code 5.3.00+})
     * @param unavailableReason human-readable reason when a capability is degraded, or empty string
     */
    record DiagnosticsCapabilities(
            boolean statisticsSupported,
            boolean offscreenDepthSupported,
            boolean renderOrderSupported,
            String unavailableReason) {

        /**
         * Normalizes optional reason string.
         *
         * @param statisticsSupported statistics support
         * @param offscreenDepthSupported offscreen depth support
         * @param renderOrderSupported render order support
         * @param unavailableReason degradation reason
         */
        public DiagnosticsCapabilities {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }

    /**
     * Immutable on-demand snapshot of model statistics for the active OWViewer model.
     *
     * @param statisticsText formatted statistics report text from {@code OWStatisticsSelectionWidget#getStatistics()} or synthesized fallback
     * @param canvasWidth model canvas width in pixels
     * @param canvasHeight model canvas height in pixels
     * @param parameterCount number of Cubism parameters
     * @param partCount number of Cubism parts
     * @param drawableCount number of Cubism drawables
     * @param offscreenCount number of offscreen rendering entries ({@code 0} on releases prior to {@code 5.3.00})
     * @param maxOffscreenDepth maximum offscreen nesting depth on {@code 5.3.00+}, or {@code null} when unsupported
     * @param offscreenDepthSupported whether offscreen depth reporting is supported on this host
     */
    record ModelStatisticsSnapshot(
            String statisticsText,
            int canvasWidth,
            int canvasHeight,
            int parameterCount,
            int partCount,
            int drawableCount,
            int offscreenCount,
            Integer maxOffscreenDepth,
            boolean offscreenDepthSupported) {

        /**
         * Normalizes optional statistics text.
         *
         * @param statisticsText formatted statistics text
         * @param canvasWidth canvas width
         * @param canvasHeight canvas height
         * @param parameterCount parameter count
         * @param partCount part count
         * @param drawableCount drawable count
         * @param offscreenCount offscreen count
         * @param maxOffscreenDepth maximum offscreen depth
         * @param offscreenDepthSupported offscreen depth support flag
         */
        public ModelStatisticsSnapshot {
            statisticsText = statisticsText == null ? "" : statisticsText;
        }
    }

    /** Type of item participating in the Cubism render order table. */
    enum RenderOrderItemType {
        /** Standard mesh drawable entry. */
        DRAWABLE,
        /** Offscreen rendering part entry ({@code 5.3.00+}). */
        OFFSCREEN
    }

    /**
     * Single entry in the OWViewer render order table.
     *
     * @param index zero-based index in the combined render-order array
     * @param id drawable ID or offscreen part ID
     * @param type entry kind ({@link RenderOrderItemType#DRAWABLE} or {@link RenderOrderItemType#OFFSCREEN})
     * @param renderOrder numeric render order value
     */
    record RenderOrderEntry(int index, String id, RenderOrderItemType type, int renderOrder) {

        /**
         * Validates entry fields.
         *
         * @param index zero-based index
         * @param id item identifier
         * @param type item kind
         * @param renderOrder numeric render order
         */
        public RenderOrderEntry {
            id = id == null ? "" : id;
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Immutable on-demand snapshot of the model render order table.
     *
     * @param supported whether render order inspection is supported on the active host version ({@code 5.3.00+})
     * @param entries ordered list of render order entries (empty when unsupported)
     * @param unavailableReason human-readable reason when unsupported, or empty string
     */
    record RenderOrderSnapshot(boolean supported, List<RenderOrderEntry> entries, String unavailableReason) {

        /**
         * Copies entries and normalizes optional reason string.
         *
         * @param supported support flag
         * @param entries render order entries
         * @param unavailableReason degradation reason
         */
        public RenderOrderSnapshot {
            entries = entries == null ? List.of() : List.copyOf(entries);
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }
}

enum UnavailableOwDiagnosticsService implements OwDiagnosticsService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow Diagnostics service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public DiagnosticsCapabilities capabilities() {
        throw unavailableError("capabilities");
    }

    @Override
    public ModelStatisticsSnapshot readStatistics() {
        throw unavailableError("readStatistics");
    }

    @Override
    public RenderOrderSnapshot readRenderOrder() {
        throw unavailableError("readRenderOrder");
    }
}
