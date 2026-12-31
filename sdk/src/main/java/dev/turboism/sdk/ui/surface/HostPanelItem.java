package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/** One item rendered inside a {@link HostPanelSection}. */
public sealed interface HostPanelItem
        permits HostPanelItem.Text, HostPanelItem.NativeParameterRow, HostPanelItem.ResponseGraph {

    /**
     * Creates a plain text item with an optional tooltip.
     *
     * @param text the visible label text, never {@code null}
     * @param tooltip the optional tooltip text, may be {@code null}
     * @return a new immutable text item
     */
    static Text text(final String text, final String tooltip) {
        return new Text(text, tooltip);
    }

    /**
     * Creates an embedded native parameter row bound to {@code parameterId}.
     *
     * @param parameterId the host parameter identifier, never {@code null}
     * @return a new native parameter row item
     */
    static NativeParameterRow nativeParameterRow(final String parameterId) {
        return new NativeParameterRow(parameterId);
    }

    /**
     * Creates a deterministic multi-curve response graph item for in-panel diagnostics.
     *
     * @param revisionKey opaque revision fingerprint used to cache curve geometry, never {@code null}
     * @param durationSeconds total plotted timeline duration in seconds (positive finite)
     * @param releaseSeconds release marker timestamp in seconds within {@code [0, durationSeconds]}
     * @param thresholdMagnitude symmetric saturation threshold magnitude (positive finite, typically {@code 1.0f})
     * @param inputSamples normalized input excitation samples, never {@code null}
     * @param outputSeries ordered output channel curves and diagnostic annotations, never {@code null}
     * @param preferredHeightPx preferred plot canvas height in logical pixels (positive)
     * @param tooltip optional tooltip for the graph canvas, may be {@code null}
     * @return a new immutable response graph item
     */
    static ResponseGraph responseGraph(
            final String revisionKey,
            final float durationSeconds,
            final float releaseSeconds,
            final float thresholdMagnitude,
            final List<Float> inputSamples,
            final List<ResponseSeries> outputSeries,
            final int preferredHeightPx,
            final String tooltip) {
        return new ResponseGraph(
                revisionKey,
                durationSeconds,
                releaseSeconds,
                thresholdMagnitude,
                inputSamples,
                outputSeries,
                preferredHeightPx,
                tooltip);
    }

    /**
     * Static text label item.
     *
     * @param text the visible label text, never {@code null}
     * @param tooltip the optional tooltip text, may be {@code null}
     */
    record Text(String text, String tooltip) implements HostPanelItem {
        /**
         * Validates non-null text for a static label item.
         *
         * @param text the visible label text, never {@code null}
         * @param tooltip the optional tooltip text, may be {@code null}
         */
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Embedded native Cubism parameter row widget that reuses the host slider and model write-back.
     *
     * @param parameterId the host parameter identifier, never {@code null}
     */
    record NativeParameterRow(String parameterId) implements HostPanelItem {
        /**
         * Validates non-null parameter identity for an embedded native row.
         *
         * @param parameterId the host parameter identifier, never {@code null}
         */
        public NativeParameterRow {
            Objects.requireNonNull(parameterId, "parameterId");
        }
    }

    /**
     * One plotted output channel series and its peak/settling summary inside a {@link ResponseGraph}.
     *
     * @param label display name for the output channel, never {@code null}
     * @param normalizedSamples normalized response samples relative to parameter half-range, never {@code null}
     * @param peakPercent peak saturation percentage (values above {@code 100.0f} indicate clipping)
     * @param clipping whether the channel exceeds 100% saturation or clips at bounds
     * @param settleText formatted post-release settling time label, never {@code null}
     * @param summaryTooltip optional tooltip for the channel summary row, may be {@code null}
     */
    record ResponseSeries(
            String label,
            List<Float> normalizedSamples,
            float peakPercent,
            boolean clipping,
            String settleText,
            String summaryTooltip) {

        /**
         * Validates required fields and defensively copies normalized sample values.
         *
         * @param label display name for the output channel, never {@code null}
         * @param normalizedSamples normalized response samples, never {@code null}
         * @param peakPercent peak saturation percentage
         * @param clipping whether the channel clips at bounds
         * @param settleText formatted post-release settling time label, never {@code null}
         * @param summaryTooltip optional tooltip for the channel summary row, may be {@code null}
         */
        public ResponseSeries {
            Objects.requireNonNull(label, "label");
            normalizedSamples = List.copyOf(Objects.requireNonNull(normalizedSamples, "normalizedSamples"));
            if (!Float.isFinite(peakPercent) || peakPercent < 0.0F) {
                throw new IllegalArgumentException("peakPercent must be a non-negative finite number.");
            }
            Objects.requireNonNull(settleText, "settleText");
        }
    }

    /**
     * Embedded deterministic multi-curve response graph rendered inside a host panel section.
     *
     * @param revisionKey opaque revision fingerprint used to cache curve geometry, never {@code null}
     * @param durationSeconds total plotted timeline duration in seconds (positive finite)
     * @param releaseSeconds release marker timestamp in seconds within {@code [0, durationSeconds]}
     * @param thresholdMagnitude symmetric saturation threshold magnitude (positive finite, typically {@code 1.0f})
     * @param inputSamples normalized input excitation samples, never {@code null}
     * @param outputSeries ordered output channel curves and diagnostic annotations, never {@code null}
     * @param preferredHeightPx preferred plot canvas height in logical pixels (positive)
     * @param tooltip optional tooltip for the graph canvas, may be {@code null}
     */
    record ResponseGraph(
            String revisionKey,
            float durationSeconds,
            float releaseSeconds,
            float thresholdMagnitude,
            List<Float> inputSamples,
            List<ResponseSeries> outputSeries,
            int preferredHeightPx,
            String tooltip)
            implements HostPanelItem {

        /**
         * Validates graph bounds and defensively copies sample and series lists.
         *
         * @param revisionKey opaque revision fingerprint used to cache curve geometry, never {@code null}
         * @param durationSeconds total plotted timeline duration in seconds
         * @param releaseSeconds release marker timestamp in seconds
         * @param thresholdMagnitude symmetric saturation threshold magnitude
         * @param inputSamples normalized input excitation samples
         * @param outputSeries ordered output channel curves
         * @param preferredHeightPx preferred plot canvas height in logical pixels
         * @param tooltip optional tooltip for the graph canvas, may be {@code null}
         */
        public ResponseGraph {
            Objects.requireNonNull(revisionKey, "revisionKey");
            if (!Float.isFinite(durationSeconds) || durationSeconds <= 0.0F) {
                throw new IllegalArgumentException("durationSeconds must be a positive finite number.");
            }
            if (!Float.isFinite(releaseSeconds) || releaseSeconds < 0.0F || releaseSeconds > durationSeconds) {
                throw new IllegalArgumentException("releaseSeconds must lie within [0, durationSeconds].");
            }
            if (!Float.isFinite(thresholdMagnitude) || thresholdMagnitude <= 0.0F) {
                throw new IllegalArgumentException("thresholdMagnitude must be a positive finite number.");
            }
            if (preferredHeightPx <= 0) {
                throw new IllegalArgumentException("preferredHeightPx must be positive.");
            }
            inputSamples = List.copyOf(Objects.requireNonNull(inputSamples, "inputSamples"));
            outputSeries = List.copyOf(Objects.requireNonNull(outputSeries, "outputSeries"));
        }
    }
}
