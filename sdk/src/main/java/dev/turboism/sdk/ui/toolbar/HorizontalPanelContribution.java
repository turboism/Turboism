package dev.turboism.sdk.ui.toolbar;

import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.PanelView;
import java.util.Objects;

/**
 * Declarative single-row interactive strip contributed above or below the modeling canvas.
 *
 * <p>Mounted in the verified Swing slot outside the OpenGL canvas surface and updated in place
 * without rebuilding the strip when a plugin re-contributes under the same {@code contributionId}.</p>
 *
 * @param contributionId stable contribution identity within the owning plugin
 * @param content declarative strip view rendered into the horizontal strip
 * @param side canvas edge where the strip attaches ({@link HorizontalToolbarContribution.HorizontalSide#TOP} or {@code BOTTOM})
 * @param visible whether the strip is currently visible (when {@code false} the strip collapses to zero height)
 */
public record HorizontalPanelContribution(
        String contributionId,
        HorizontalStripView content,
        HorizontalToolbarContribution.HorizontalSide side,
        boolean visible) {

    /**
     * Validates the contribution fields.
     *
     * @param contributionId stable contribution identity
     * @param content declarative strip view
     * @param side canvas edge where the strip attaches
     * @param visible whether the strip is visible
     */
    public HorizontalPanelContribution {
        if (contributionId == null || contributionId.isBlank()) {
            throw new IllegalArgumentException("contributionId must not be blank");
        }
        contributionId = contributionId.strip();
        content = Objects.requireNonNull(content, "content");
        side = Objects.requireNonNull(side, "side");
    }

    /**
     * Convenience factory creating a horizontal panel contribution backed by a {@link PanelView}.
     *
     * @param contributionId stable contribution identity
     * @param panelView declarative panel view
     * @param side canvas edge where the strip attaches
     * @param visible whether the strip is visible
     * @return horizontal panel contribution
     */
    public static HorizontalPanelContribution ofPanel(
            final String contributionId,
            final PanelView panelView,
            final HorizontalToolbarContribution.HorizontalSide side,
            final boolean visible) {
        return new HorizontalPanelContribution(contributionId, HorizontalStripView.ofPanel(panelView), side, visible);
    }
}
