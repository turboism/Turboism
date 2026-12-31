package dev.turboism.plugin.skinningweighttools.ui;

import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.ArtMeshItem;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Searchable ArtMesh selector combining a live filter field, combo box, and an on-demand
 * "Read Current Selection" button that smoothly falls back to manual search when the host
 * selection is empty or unavailable.
 */
public final class SearchableArtMeshSelector extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Supplier<List<String>> selectionReader;
    private final transient JTextField filterField = new JTextField();
    private final transient DefaultComboBoxModel<ArtMeshItem> comboModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<ArtMeshItem> comboBox = new JComboBox<>(comboModel);
    private final transient JButton useSelectionButton;
    private final transient List<Runnable> changeListeners = new ArrayList<>();

    private transient List<ArtMeshItem> allMeshes = List.of();
    private transient boolean updating;
    private transient Runnable onEmptySelectionNotice;

    /**
     * Creates a searchable ArtMesh selector.
     *
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs from the host
     */
    public SearchableArtMeshSelector(
            final Function<String, String> text, final Supplier<List<String>> selectionReader) {
        super(new BorderLayout(6, 4));
        this.text = Objects.requireNonNull(text, "text");
        this.selectionReader = Objects.requireNonNull(selectionReader, "selectionReader");
        setOpaque(false);

        filterField.setToolTipText(text.apply("selector.filter.tooltip"));
        filterField.setPreferredSize(new Dimension(110, 26));
        comboBox.setPreferredSize(new Dimension(260, 26));
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyFilter();
            }
        });

        comboBox.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ArtMeshItem item) {
                    setText(item.displayLabel());
                } else {
                    setText(text.apply("selector.artMesh.none"));
                }
                return this;
            }
        });
        comboBox.addActionListener(e -> {
            if (!updating) {
                notifyListeners();
            }
        });

        useSelectionButton = new JButton(text.apply("selector.button.useSelection"));
        useSelectionButton.setToolTipText(text.apply("selector.button.useSelection.tooltip"));
        useSelectionButton.addActionListener(e -> applyCurrentSelection(0));

        add(filterField, BorderLayout.WEST);
        add(comboBox, BorderLayout.CENTER);
        add(useSelectionButton, BorderLayout.EAST);
    }

    /**
     * Sets an optional callback invoked when the user clicks "Read Current Selection" and the host
     * returns an empty selection.
     *
     * @param callback notice callback
     */
    public void setOnEmptySelectionNotice(final Runnable callback) {
        this.onEmptySelectionNotice = callback;
    }

    /**
     * Adds a listener notified when the selected ArtMesh changes.
     *
     * @param listener change listener
     */
    public void addSelectionListener(final Runnable listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    /**
     * Replaces the available ArtMesh items while preserving the current selection if still present.
     *
     * @param meshes available ArtMesh items
     */
    public void setArtMeshes(final List<ArtMeshItem> meshes) {
        final String previousId = selectedArtMeshId().orElse(null);
        this.allMeshes = meshes == null ? List.of() : List.copyOf(meshes);
        applyFilterPreserving(previousId);
    }

    /**
     * Returns the currently selected ArtMesh ID, if any.
     *
     * @return selected ArtMesh ID
     */
    public Optional<String> selectedArtMeshId() {
        final Object selected = comboBox.getSelectedItem();
        if (selected instanceof ArtMeshItem item) {
            return Optional.of(item.id());
        }
        return Optional.empty();
    }

    /**
     * Selects the ArtMesh with the given ID, clearing the filter if necessary to make it visible.
     *
     * @param artMeshId ArtMesh ID to select
     * @return {@code true} if the ID existed and was selected
     */
    public boolean selectArtMeshId(final String artMeshId) {
        if (artMeshId == null || artMeshId.isBlank()) {
            return false;
        }
        ArtMeshItem match = null;
        for (final ArtMeshItem item : allMeshes) {
            if (item.id().equals(artMeshId)) {
                match = item;
                break;
            }
        }
        if (match == null) {
            return false;
        }
        if (!filterField.getText().isBlank() && !matchesFilter(match, filterField.getText())) {
            updating = true;
            try {
                filterField.setText("");
            } finally {
                updating = false;
            }
            applyFilterPreserving(artMeshId);
            notifyListeners();
            return true;
        }
        updating = true;
        try {
            comboBox.setSelectedItem(match);
        } finally {
            updating = false;
        }
        notifyListeners();
        return true;
    }

    /**
     * Reads current host selection on demand and selects the {@code preferredIndex}-th selected
     * ArtMesh (falling back to index 0).
     *
     * @param preferredIndex preferred index in the host selection list
     * @return {@code true} if a matching ArtMesh was selected
     */
    public boolean applyCurrentSelection(final int preferredIndex) {
        final List<String> selectedIds = selectionReader.get();
        if (selectedIds == null || selectedIds.isEmpty()) {
            if (onEmptySelectionNotice != null) {
                onEmptySelectionNotice.run();
            }
            return false;
        }
        final int idx = preferredIndex >= 0 && preferredIndex < selectedIds.size() ? preferredIndex : 0;
        if (selectArtMeshId(selectedIds.get(idx))) {
            return true;
        }
        for (final String candidate : selectedIds) {
            if (selectArtMeshId(candidate)) {
                return true;
            }
        }
        if (onEmptySelectionNotice != null) {
            onEmptySelectionNotice.run();
        }
        return false;
    }

    /**
     * Sets the search filter text programmatically (for testing).
     *
     * @param query filter text
     */
    public void setFilterText(final String query) {
        filterField.setText(query == null ? "" : query);
    }

    /**
     * Returns the number of currently visible filtered ArtMesh entries.
     *
     * @return visible item count
     */
    public int visibleItemCount() {
        return comboModel.getSize();
    }

    @Override
    public void setEnabled(final boolean enabled) {
        super.setEnabled(enabled);
        filterField.setEnabled(enabled);
        comboBox.setEnabled(enabled);
        useSelectionButton.setEnabled(enabled);
    }

    private void applyFilter() {
        if (updating) {
            return;
        }
        final String currentId = selectedArtMeshId().orElse(null);
        applyFilterPreserving(currentId);
        notifyListeners();
    }

    private void applyFilterPreserving(final String preferredId) {
        final String query = filterField.getText();
        updating = true;
        try {
            comboModel.removeAllElements();
            ArtMeshItem restored = null;
            for (final ArtMeshItem item : allMeshes) {
                if (matchesFilter(item, query)) {
                    comboModel.addElement(item);
                    if (preferredId != null && item.id().equals(preferredId)) {
                        restored = item;
                    }
                }
            }
            if (restored != null) {
                comboBox.setSelectedItem(restored);
            } else if (comboModel.getSize() > 0) {
                comboBox.setSelectedIndex(0);
            }
        } finally {
            updating = false;
        }
    }

    private static boolean matchesFilter(final ArtMeshItem item, final String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return true;
        }
        final String q = rawQuery.trim().toLowerCase(Locale.ROOT);
        return item.id().toLowerCase(Locale.ROOT).contains(q)
                || item.name().toLowerCase(Locale.ROOT).contains(q);
    }

    private void notifyListeners() {
        for (final Runnable listener : changeListeners) {
            listener.run();
        }
    }
}
