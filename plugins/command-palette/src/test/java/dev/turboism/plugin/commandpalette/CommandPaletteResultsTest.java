package dev.turboism.plugin.commandpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

class CommandPaletteResultsTest {

    @Test
    void filteringDoesNotRenderEveryResultToMeasureListWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final DefaultListModel<CommandMatcher.Match> model = new DefaultListModel<>();
            final var list = CommandPaletteDialog.createResultList(model);
            final var renderer = list.getCellRenderer();
            final AtomicInteger renders = new AtomicInteger();
            list.setCellRenderer((view, match, index, selected, focused) -> {
                renders.incrementAndGet();
                return renderer.getListCellRendererComponent(view, match, index, selected, focused);
            });
            final JScrollPane scroll = new JScrollPane(list);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setSize(new Dimension(540, 240));
            final List<CommandMatcher.Entry> entries = new ArrayList<>();
            for (int index = 0; index < 300; index++) {
                entries.add(CommandMatcher.Entry.action("test.plugin", "command." + index, "Command " + index));
            }
            for (final String query : List.of("c", "co", "com", "comm")) {
                model.clear();
                model.addAll(CommandMatcher.match(query, entries));
                assertEquals(300, model.size());
                list.getPreferredSize();
                scroll.doLayout();
                scroll.getViewport().doLayout();
                assertTrue(list.getScrollableTracksViewportWidth());
                assertEquals(scroll.getViewport().getExtentSize().width, list.getWidth());
            }
            // Layout must not HTML-render hundreds of offscreen rows on each keystroke.
            assertEquals(0, renders.get());
        });
    }

    @Test
    void matchRendererUsesSelectionForegroundAndMeetsContrastInDarkAndLightThemes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final Pattern fontColor = Pattern.compile("color='(#[0-9a-fA-F]{6})'");
            final Object prevBg = UIManager.get("List.background");
            final Object prevFg = UIManager.get("List.foreground");
            final Object prevSelBg = UIManager.get("List.selectionBackground");
            final Object prevSelFg = UIManager.get("List.selectionForeground");
            final Object prevAccent = UIManager.get("Component.accentColor");
            try {
                final DefaultListModel<CommandMatcher.Match> model = new DefaultListModel<>();
                final var list = CommandPaletteDialog.createResultList(model);
                final var entry = CommandMatcher.Entry.action(
                        "test.plugin", "start.or.end.mesh.editor", "Start or End Mesh Editor");
                final var match = CommandMatcher.match("mesh", List.of(entry)).get(0);

                // Dark theme (matches approved Stitch design palette)
                assertThemeRendering(
                        list,
                        match,
                        fontColor,
                        new Color(0x1F1F22),
                        new Color(0xE4E1E6),
                        new Color(0x2563EB),
                        new Color(0xEEEFFF),
                        new Color(0x7BD0FF));

                // Light theme with light selection background (Metal-like)
                assertThemeRendering(
                        list,
                        match,
                        fontColor,
                        Color.WHITE,
                        new Color(0x1A1A1A),
                        new Color(0xB8CFE5),
                        Color.BLACK,
                        new Color(0x0052CC));

                // Light theme with dark blue selection background
                assertThemeRendering(
                        list,
                        match,
                        fontColor,
                        Color.WHITE,
                        new Color(0x1A1A1A),
                        new Color(0x0052CC),
                        Color.WHITE,
                        null);
            } finally {
                UIManager.put("List.background", prevBg);
                UIManager.put("List.foreground", prevFg);
                UIManager.put("List.selectionBackground", prevSelBg);
                UIManager.put("List.selectionForeground", prevSelFg);
                UIManager.put("Component.accentColor", prevAccent);
            }
        });
    }

    private static void assertThemeRendering(
            final javax.swing.JList<CommandMatcher.Match> list,
            final CommandMatcher.Match match,
            final Pattern fontColor,
            final Color listBg,
            final Color listFg,
            final Color selBg,
            final Color selFg,
            final Color accent) {
        UIManager.put("List.background", listBg);
        UIManager.put("List.foreground", listFg);
        UIManager.put("List.selectionBackground", selBg);
        UIManager.put("List.selectionForeground", selFg);
        UIManager.put("Component.accentColor", accent);

        for (final boolean selected : new boolean[] {false, true}) {
            final Component rendered =
                    list.getCellRenderer().getListCellRendererComponent(list, match, 0, selected, selected);
            final Color expectedBg = selected ? selBg : listBg;
            final Color expectedFg = selected ? selFg : listFg;
            assertEquals(expectedBg, rendered.getBackground());

            final List<JLabel> labels = collectLabels(rendered);
            assertEquals(2, labels.size());
            for (final JLabel label : labels) {
                assertEquals(expectedFg, label.getForeground());
                final Matcher colorMatcher = fontColor.matcher(label.getText());
                assertTrue(colorMatcher.find(), "expected highlight color tag in " + label.getText());
                final String hex = colorMatcher.group(1);
                assertTrue(!"#009600".equalsIgnoreCase(hex), "hardcoded #009600 must not be used");
                final Color highlight = Color.decode(hex);
                final double ratio = CommandPaletteDialog.contrastRatio(highlight, expectedBg);
                assertTrue(
                        ratio >= 4.5,
                        "expected >= 4.5:1 contrast for " + hex + " on " + expectedBg + " but got " + ratio);
            }
        }
    }

    private static List<JLabel> collectLabels(final Component component) {
        final List<JLabel> labels = new ArrayList<>();
        if (component instanceof JLabel label) {
            labels.add(label);
        } else if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                labels.addAll(collectLabels(child));
            }
        }
        return labels;
    }
}
