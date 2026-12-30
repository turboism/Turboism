package dev.turboism.ui.toolbar;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import java.util.Optional;
import java.util.function.BiConsumer;
import javax.swing.JComponent;

/**
 * Adapter bridging {@link PanelView} rendering and in-place updates into {@code dev.turboism.ui.toolbar}
 * without introducing a package dependency cycle back to {@code dev.turboism.ui.panel}.
 */
public interface HorizontalPanelViewAdapter {

    /**
     * Renders a {@link PanelView} into a Swing component.
     *
     * @param view declarative panel view
     * @param action action dispatcher
     * @return rendered Swing component
     */
    JComponent render(PanelView view, BiConsumer<String, Optional<UiActionEvent>> action);

    /**
     * Updates an existing Swing component in place when compatible, or renders a replacement.
     *
     * @param current existing Swing component
     * @param view next panel view
     * @param action action dispatcher
     * @return updated or replacement Swing component
     */
    JComponent update(JComponent current, PanelView view, BiConsumer<String, Optional<UiActionEvent>> action);
}
