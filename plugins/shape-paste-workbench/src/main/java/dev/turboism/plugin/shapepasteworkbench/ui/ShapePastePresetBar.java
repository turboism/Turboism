package dev.turboism.plugin.shapepasteworkbench.ui;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePreset;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePresetStore;
import dev.turboism.sdk.storage.PluginStorage;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/**
 * Package-private preset management bar for selecting built-in or custom presets and performing
 * Save As, Rename, and Delete operations.
 */
final class ShapePastePresetBar extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Component dialogParent;
    private final transient Function<String, String> text;
    private final transient ShapePastePresetStore presetStore;
    private final transient Supplier<PluginStorage> storageResolver;
    private final transient Consumer<ShapePastePreset> onApplyPreset;
    private final transient Consumer<String> onSaveCustomPreset;
    private final transient Consumer<String> onStatusInfo;

    private final transient DefaultComboBoxModel<ShapePastePreset> presetComboModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<ShapePastePreset> presetCombo = new JComboBox<>(presetComboModel);
    private final transient JButton savePresetButton;
    private final transient JButton renamePresetButton;
    private final transient JButton deletePresetButton;

    private transient boolean syncingPresetSelection;

    ShapePastePresetBar(
            final Component dialogParent,
            final Function<String, String> text,
            final ShapePastePresetStore presetStore,
            final Supplier<PluginStorage> storageResolver,
            final Consumer<ShapePastePreset> onApplyPreset,
            final Consumer<String> onSaveCustomPreset,
            final Consumer<String> onStatusInfo) {
        super(new FlowLayout(FlowLayout.LEFT, 6, 4));
        this.dialogParent = Objects.requireNonNull(dialogParent, "dialogParent");
        this.text = Objects.requireNonNull(text, "text");
        this.presetStore = Objects.requireNonNull(presetStore, "presetStore");
        this.storageResolver = Objects.requireNonNull(storageResolver, "storageResolver");
        this.onApplyPreset = Objects.requireNonNull(onApplyPreset, "onApplyPreset");
        this.onSaveCustomPreset = Objects.requireNonNull(onSaveCustomPreset, "onSaveCustomPreset");
        this.onStatusInfo = Objects.requireNonNull(onStatusInfo, "onStatusInfo");

        setOpaque(false);
        setBorder(BorderFactory.createTitledBorder(text.apply("preset.section.title")));

        savePresetButton = new JButton(text.apply("preset.button.saveAs"));
        savePresetButton.addActionListener(e -> promptSaveCustomPreset());
        renamePresetButton = new JButton(text.apply("preset.button.rename"));
        renamePresetButton.addActionListener(e -> promptRenameSelectedPreset());
        deletePresetButton = new JButton(text.apply("preset.button.delete"));
        deletePresetButton.addActionListener(e -> deleteSelectedPreset());

        configurePresetCombo();
        add(new JLabel(text.apply("preset.label.active")));
        add(presetCombo);
        add(savePresetButton);
        add(renamePresetButton);
        add(deletePresetButton);
    }

    void reload(final String selectedId) {
        syncingPresetSelection = true;
        try {
            presetComboModel.removeAllElements();
            ShapePastePreset toSelect = null;
            for (final ShapePastePreset preset : presetStore.allPresets()) {
                presetComboModel.addElement(preset);
                if (preset.id().equals(selectedId)) {
                    toSelect = preset;
                }
            }
            if (toSelect == null && presetComboModel.getSize() > 0) {
                toSelect = presetComboModel.getElementAt(0);
            }
            if (toSelect != null) {
                presetCombo.setSelectedItem(toSelect);
                updateActionButtons(toSelect);
            }
        } finally {
            syncingPresetSelection = false;
        }
    }

    private void configurePresetCombo() {
        presetCombo.setPreferredSize(new Dimension(260, 26));
        presetCombo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ShapePastePreset preset) {
                    setText(formatPresetDisplayName(preset));
                }
                return this;
            }
        });
        presetCombo.addActionListener(e -> {
            if (syncingPresetSelection) {
                return;
            }
            final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
            if (selected != null) {
                onApplyPreset.accept(selected);
                presetStore.setLastUsedPresetId(selected.id(), storageResolver.get());
                updateActionButtons(selected);
                onStatusInfo.accept(
                        MessageFormat.format(text.apply("preset.status.loaded"), formatPresetDisplayName(selected)));
            }
        });
    }

    private void updateActionButtons(final ShapePastePreset selected) {
        final boolean isCustom = selected != null && !selected.builtIn();
        renamePresetButton.setEnabled(isCustom);
        deletePresetButton.setEnabled(isCustom);
    }

    private void promptSaveCustomPreset() {
        final String name = JOptionPane.showInputDialog(
                dialogParent,
                text.apply("preset.dialog.savePrompt"),
                text.apply("preset.button.saveAs"),
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        onSaveCustomPreset.accept(name.trim());
    }

    private void promptRenameSelectedPreset() {
        final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
        if (selected == null || selected.builtIn()) {
            return;
        }
        final Object input = JOptionPane.showInputDialog(
                dialogParent,
                text.apply("preset.dialog.renamePrompt"),
                text.apply("preset.button.rename"),
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                selected.name());
        if (input instanceof String newName && !newName.isBlank()) {
            presetStore
                    .renameCustomPreset(selected.id(), newName.trim(), storageResolver.get())
                    .ifPresent(updated -> {
                        reload(updated.id());
                        onStatusInfo.accept(MessageFormat.format(text.apply("preset.status.renamed"), updated.name()));
                    });
        }
    }

    private void deleteSelectedPreset() {
        final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
        if (selected == null || selected.builtIn()) {
            return;
        }
        if (presetStore.deleteCustomPreset(selected.id(), storageResolver.get())) {
            reload(ShapePastePreset.BUILTIN_FULL_OVERWRITE);
            onApplyPreset.accept(presetStore.lastUsedPreset());
            onStatusInfo.accept(MessageFormat.format(text.apply("preset.status.deleted"), selected.name()));
        }
    }

    private String formatPresetDisplayName(final ShapePastePreset preset) {
        return preset.builtIn() ? text.apply(preset.name()) : preset.name();
    }
}
