package dev.turboism.ui;

import dev.turboism.adapter.cubism.deformer.DeformerColors;
import dev.turboism.sdk.appearance.DeformerPart;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.FormDialogField;
import dev.turboism.sdk.ui.FormDialogRequest;
import dev.turboism.sdk.ui.FormFieldKind;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;

final class DeformerColorPanel implements AutoCloseable {
    static final String PREVIEW = "ui.appearance.preview";
    private static final String TITLE = "theme.deformer.title";
    private static final String INTERFACE = "theme.interface.title";
    private static final String METADATA = "theme.metadata.title";
    private static final int INTERFACE_INDEX = 0;
    private static final String RESET_ALL = "theme.deformer.resetAll";
    private static final int ALPHA_SHIFT = Integer.SIZE - Byte.SIZE;
    private static final String DEFAULT = "theme.deformer.default";
    private static final String RESET = "theme.deformer.reset";
    private static final String OPACITY = "theme.deformer.opacity";
    private static final String HEX = "#%06X";
    private static final String HEX_SAMPLE = "#DDDDDD";
    private static final String PERCENT = "%d%%";
    private static final int RGB_MASK = 0xFFFFFF;
    private static final int OPAQUE = 255;
    private static final int FULL = 100;
    private static final int GAP = 8;
    private static final int WIDTH = 680;
    private static final int HEIGHT = 480;
    private static final int SWATCH = 20;
    private final Map<DeformerPart, Integer> draft = new EnumMap<>(DeformerPart.class);

    static boolean isColor(FormDialogField field) {
        return field.kind() == FormFieldKind.DEFORMER_COLOR;
    }

    static DeformerColorPanel attach(
            FormDialogRequest request, JPanel fields, JPanel metadata, JPanel content, PluginLocalization text) {
        final var editor = new DeformerColorPanel();
        final var values = new LinkedHashMap<String, String>();
        final var labels = new LinkedHashMap<String, String>();
        for (var field : request.fields()) {
            if (isColor(field)) {
                values.put(field.id(), field.value());
                labels.put(field.id(), field.label());
            }
        }
        if (values.isEmpty()) {
            content.add(fields, BorderLayout.CENTER);
            return editor;
        }
        editor.draft.putAll(DeformerPart.read(values));
        final var rows = new JPanel(new GridLayout(0, 1, GAP, GAP));
        final Runnable refresh = () -> {
            rows.removeAll();
            for (var part : DeformerPart.values()) {
                if (labels.containsKey(part.key())) rows.add(editor.row(part, labels.get(part.key()), text));
            }
            rows.revalidate();
            rows.repaint();
        };
        refresh.run();
        final var tabs = new JTabbedPane();
        tabs.setPreferredSize(new Dimension(WIDTH, HEIGHT));
        tabs.addTab(text.text(INTERFACE), new JScrollPane(fields));
        final var page = new JPanel(new BorderLayout(GAP, GAP));
        page.add(new JScrollPane(rows), BorderLayout.CENTER);
        final var resetAll = new JButton(text.text(RESET_ALL));
        resetAll.addActionListener(event -> {
            editor.draft.clear();
            refresh.run();
            editor.preview();
        });
        page.add(resetAll, BorderLayout.SOUTH);
        tabs.addTab(text.text(TITLE), page);
        if (metadata.getComponentCount() > 0) {
            tabs.addTab(text.text(METADATA), new JScrollPane(metadata));
        }
        tabs.addChangeListener(event -> {
            if (tabs.getSelectedComponent() == page) editor.preview();
            else editor.close();
        });
        if (fields.getComponentCount() == 0) {
            tabs.setEnabledAt(INTERFACE_INDEX, false);
            tabs.setSelectedComponent(page);
        }
        content.add(tabs, BorderLayout.CENTER);
        return editor;
    }

    private JPanel row(DeformerPart part, String label, PluginLocalization text) {
        final var row = new JPanel(new BorderLayout(GAP, GAP));
        final var controls = new JPanel(new FlowLayout(FlowLayout.LEADING, GAP, 0));
        final var swatch = new JLabel();
        swatch.setPreferredSize(new Dimension(SWATCH, SWATCH));
        final var pick = new JButton(HEX_SAMPLE);
        final var size = pick.getPreferredSize();
        pick.setText(text.text(DEFAULT));
        size.width = Math.max(size.width + GAP, pick.getPreferredSize().width);
        pick.setPreferredSize(size);
        final var opacity = new JSlider(0, FULL);
        final var value = new JLabel(PERCENT.formatted(FULL), JLabel.TRAILING);
        value.setPreferredSize(value.getPreferredSize());
        final var reset = new JButton(text.text(RESET));
        pick.getAccessibleContext().setAccessibleName(label);
        opacity.getAccessibleContext().setAccessibleName(label + " " + text.text(OPACITY));
        final Runnable refresh = () -> {
            final Integer color = draft.get(part);
            pick.setText(color == null ? text.text(DEFAULT) : HEX.formatted(color & RGB_MASK));
            swatch.setOpaque(color != null);
            swatch.setBackground(color == null ? null : new Color(color));
            reset.setEnabled(color != null);
            opacity.setEnabled(color != null);
            opacity.setValue(
                    color == null ? FULL : Math.round((float) new Color(color, true).getAlpha() * FULL / OPAQUE));
            value.setText(color == null ? "" : PERCENT.formatted(opacity.getValue()));
        };
        refresh.run();
        pick.addActionListener(event -> {
            final Integer before = draft.get(part);
            final Color initial = before == null ? Color.WHITE : new Color(before, true);
            final var chooser = new JColorChooser(initial);
            chooser.getSelectionModel().addChangeListener(change -> {
                draft.put(part, chooser.getColor().getRGB());
                preview();
            });
            final var dialog = JColorChooser.createDialog(
                    row,
                    label,
                    true,
                    chooser,
                    ok -> {
                        draft.put(part, chooser.getColor().getRGB());
                    },
                    cancel -> {
                        if (before == null) draft.remove(part);
                        else draft.put(part, before);
                    });
            dialog.setVisible(true);
            dialog.dispose();
            refresh.run();
            preview();
        });
        opacity.addChangeListener(event -> {
            final Integer color = draft.get(part);
            if (color == null) return;
            if (Math.round((float) (color >>> ALPHA_SHIFT) * FULL / OPAQUE) == opacity.getValue()) return;
            final int alpha = Math.round((float) opacity.getValue() * OPAQUE / FULL);
            draft.put(part, (color & RGB_MASK) | (alpha << ALPHA_SHIFT));
            value.setText(PERCENT.formatted(opacity.getValue()));
            preview();
        });
        reset.addActionListener(event -> {
            draft.remove(part);
            refresh.run();
            preview();
        });
        controls.add(swatch);
        controls.add(pick);
        controls.add(new JLabel(text.text(OPACITY)));
        controls.add(opacity);
        controls.add(value);
        controls.add(reset);
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(controls, BorderLayout.EAST);
        return row;
    }

    private void preview() {
        DeformerColors.preview(this, draft);
    }

    Map<String, String> collect(Map<String, String> fields) {
        final var values = new LinkedHashMap<>(fields);
        draft.forEach((part, argb) -> values.put(part.key(), part.format(argb)));
        return Map.copyOf(values);
    }

    @Override
    public void close() {
        DeformerColors.endPreview(this);
    }
}
