package dev.turboism.plugin.commandpalette;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.Locale;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;

/** Renders both non-selectable section headers and selectable command/action rows. */
final class PaletteSectionedRowRenderer implements ListCellRenderer<PaletteRow> {

    private final CommandPaletteDialog.MatchRenderer itemRenderer = new CommandPaletteDialog.MatchRenderer();
    private final JPanel headerPanel = new JPanel(new BorderLayout());
    private final JLabel headerLabel = new JLabel();
    private final Predicate<String> isPinned;

    PaletteSectionedRowRenderer(final Predicate<String> isPinned) {
        this.isPinned = isPinned != null ? isPinned : id -> false;
        headerPanel.setOpaque(true);
        headerPanel.setBorder(BorderFactory.createEmptyBorder(6, 12, 2, 12));
        headerLabel.setFont(headerLabel
                .getFont()
                .deriveFont(Font.BOLD, Math.max(10f, headerLabel.getFont().getSize() - 2f)));
        headerPanel.add(headerLabel, BorderLayout.CENTER);
    }

    @Override
    public Component getListCellRendererComponent(
            final JList<? extends PaletteRow> list,
            final PaletteRow value,
            final int index,
            final boolean selected,
            final boolean focused) {
        if (value instanceof PaletteRow.Header header) {
            final Color background = CommandPaletteDialog.color("List.background", Color.WHITE);
            final Color foreground = CommandPaletteDialog.color("List.foreground", Color.BLACK);
            headerPanel.setBackground(background);
            headerLabel.setForeground(PaletteColors.sectionHeaderForeground(background, foreground));
            headerLabel.setText(header.title().toUpperCase(Locale.ROOT));
            return headerPanel;
        }
        if (value instanceof PaletteRow.Item item) {
            itemRenderer.applyMatch(
                    item.match(), selected, isPinned.test(item.match().entry().id()));
            return itemRenderer;
        }
        return headerPanel;
    }
}
