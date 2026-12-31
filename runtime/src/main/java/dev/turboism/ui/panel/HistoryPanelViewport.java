package dev.turboism.ui.panel;

import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JScrollPane;

/** Follows new history entries while retaining the viewport during cursor-only changes. */
final class HistoryPanelViewport {
    private static final String HISTORY_PLUGIN_ID = "dev.turboism.plugin.historypanel";
    private static final String HISTORY_PANEL_ID = "history.panel";

    private List<String> entryIds = List.of();
    private JScrollPane activeScroll;
    private ScrollRequest pending;

    static Optional<HistoryPanelViewport> forPanel(final EmbeddedPanelContributionDescriptor descriptor) {
        return HISTORY_PLUGIN_ID.equals(descriptor.pluginId()) && HISTORY_PANEL_ID.equals(descriptor.contributionId())
                ? Optional.of(new HistoryPanelViewport())
                : Optional.empty();
    }

    void update(final JComponent content, final PanelView view) {
        final List<String> nextIds = entryIds(view);
        final boolean hasNewEntry = !nextIds.isEmpty() && !entryIds.contains(nextIds.get(nextIds.size() - 1));
        entryIds = nextIds;
        final JScrollPane previous = activeScroll;
        final JScrollPane scroll = findScrollPane(content);
        activeScroll = scroll;
        if (scroll == null || nextIds.isEmpty()) {
            pending = null;
            return;
        }
        if (scroll.getViewport().getView() instanceof Container rows) {
            for (Component row : rows.getComponents()) {
                if (row instanceof InlineLabelCheckBox label) {
                    label.emphasizeObjectNames();
                } else if (row instanceof InlineLabelText label) {
                    label.emphasizeObjectNames();
                } else if (row instanceof JCheckBox checkbox) {
                    final Font font = checkbox.getFont();
                    final int style =
                            checkbox.isSelected() ? font.getStyle() & ~Font.ITALIC : font.getStyle() | Font.ITALIC;
                    if (style != font.getStyle()) {
                        checkbox.setFont(font.deriveFont(style));
                    }
                }
            }
        }
        if (previous == scroll && !hasNewEntry) {
            return;
        }
        final boolean follow = hasNewEntry || pending != null && pending.follow();
        final int position = pending != null
                ? pending.position()
                : previous != null ? previous.getVerticalScrollBar().getValue() : 0;
        pending = new ScrollRequest(scroll, follow, position);
        EdtDispatch.postDeferred("history-panel-viewport", () -> apply(scroll));
    }

    private void apply(final JScrollPane scroll) {
        final ScrollRequest request = pending;
        if (request == null || request.scroll() != scroll) {
            return;
        }
        pending = null;
        if (scroll.getParent() != null) {
            final var scrollbar = scroll.getVerticalScrollBar();
            scrollbar.setValue(request.follow() ? scrollbar.getMaximum() : request.position());
        }
    }

    private static List<String> entryIds(final PanelView view) {
        final PanelView.Scroll scroll = view instanceof PanelView.Scroll direct
                ? direct
                : view instanceof PanelView.Column layout
                        ? layout.children().stream()
                                .filter(PanelView.Scroll.class::isInstance)
                                .map(PanelView.Scroll.class::cast)
                                .findFirst()
                                .orElse(null)
                        : null;
        if (scroll == null || !(scroll.child() instanceof PanelView.Column column)) {
            return List.of();
        }
        return column.children().stream()
                .filter(PanelView.Toggle.class::isInstance)
                .map(PanelView.Toggle.class::cast)
                .map(PanelView.Toggle::id)
                .toList();
    }

    private static JScrollPane findScrollPane(final JComponent content) {
        if (content instanceof JScrollPane scroll) {
            return scroll;
        }
        return Arrays.stream(content.getComponents())
                .filter(JScrollPane.class::isInstance)
                .map(JScrollPane.class::cast)
                .findFirst()
                .orElse(null);
    }

    private record ScrollRequest(JScrollPane scroll, boolean follow, int position) {}
}
