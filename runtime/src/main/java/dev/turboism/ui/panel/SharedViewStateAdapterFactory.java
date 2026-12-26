package dev.turboism.ui.panel;

import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.ui.host.SharedViewStateAdapter;
import javax.swing.JComponent;

/** Creates per-view state adapters for shared palette portals without coupling panel and filter packages. */
@FunctionalInterface
public interface SharedViewStateAdapterFactory {

    /**
     * Builds an adapter for {@code target}, or returns {@code null} when no isolation is needed.
     *
     * @param kind semantic palette kind
     * @param target live Swing component shared across views
     * @param independentFilter whether each view receives an independent filter bar
     * @return view-state adapter, or {@code null}
     */
    SharedViewStateAdapter create(PaletteTabInfo.Kind kind, JComponent target, boolean independentFilter);
}
