package dev.turboism.plugin.shapepasteworkbench.ui;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteModelSnapshot.SelectableObject;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Searchable multi-select model object picker with a live filter field and an on-demand
 * "Use Selection" button that selects matching objects from the active Cubism Editor selection.
 */
public final class SearchableObjectListPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Supplier<List<String>> selectionReader;
    private final transient JTextField filterField = new JTextField();
    private final transient DefaultListModel<SelectableObject> listModel = new DefaultListModel<>();
    private final transient JList<SelectableObject> objectList = new JList<>(listModel);
    private final transient JButton useSelectionButton;

    private transient List<SelectableObject> allObjects = List.of();
    private transient Runnable onEmptySelectionNotice;

    /**
     * Creates a searchable multi-select object list panel.
     *
     * @param text localization function
     * @param selectionReader supplier returning currently selected Cubism object IDs
     */
    public SearchableObjectListPanel(
            final Function<String, String> text, final Supplier<List<String>> selectionReader) {
        super(new BorderLayout(4, 4));
        this.text = Objects.requireNonNull(text, "text");
        this.selectionReader = Objects.requireNonNull(selectionReader, "selectionReader");
        setOpaque(false);

        filterField.setToolTipText(text.apply("selector.filter.tooltip"));
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyFilter(selectedObjectIds());
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyFilter(selectedObjectIds());
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyFilter(selectedObjectIds());
            }
        });

        useSelectionButton = new JButton(text.apply("selector.button.useSelection"));
        useSelectionButton.setToolTipText(text.apply("selector.button.useSelection.tooltip"));
        useSelectionButton.addActionListener(e -> applyCurrentSelection());

        final JPanel topBar = new JPanel(new BorderLayout(4, 0));
        topBar.setOpaque(false);
        topBar.add(filterField, BorderLayout.CENTER);
        topBar.add(useSelectionButton, BorderLayout.EAST);

        objectList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        objectList.setVisibleRowCount(5);
        objectList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SelectableObject item) {
                    setText(item.displayLabel());
                }
                return this;
            }
        });

        final JScrollPane scroll = new JScrollPane(objectList);
        scroll.setPreferredSize(new Dimension(280, 112));

        add(topBar, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    /**
     * Registers a callback invoked when "Use Selection" finds no matching selected objects.
     *
     * @param callback notice callback
     */
    public void setOnEmptySelectionNotice(final Runnable callback) {
        this.onEmptySelectionNotice = callback;
    }

    /**
     * Replaces the available object list while preserving any still-present selected IDs.
     *
     * @param objects new selectable objects
     */
    public void setObjects(final List<SelectableObject> objects) {
        final List<String> previous = selectedObjectIds();
        this.allObjects = List.copyOf(Objects.requireNonNull(objects, "objects"));
        applyFilter(previous);
    }

    /**
     * Returns the ordered list of currently highlighted object IDs in the list.
     *
     * @return selected object IDs
     */
    public List<String> selectedObjectIds() {
        final List<SelectableObject> selected = objectList.getSelectedValuesList();
        if (selected.isEmpty()) {
            return List.of();
        }
        final List<String> ids = new ArrayList<>(selected.size());
        for (final SelectableObject item : selected) {
            ids.add(item.objectId());
        }
        return List.copyOf(ids);
    }

    /**
     * Selects the specified object IDs in the list (clearing the filter if needed so they are visible).
     *
     * @param ids object IDs to select
     * @return number of matched items selected
     */
    public int selectObjectIds(final List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            objectList.clearSelection();
            return 0;
        }
        final Set<String> wanted = new LinkedHashSet<>(ids);
        if (!filterField.getText().isBlank()) {
            filterField.setText("");
        }
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < listModel.size(); i++) {
            if (wanted.contains(listModel.get(i).objectId())) {
                indices.add(i);
            }
        }
        if (indices.isEmpty()) {
            objectList.clearSelection();
            return 0;
        }
        final int[] raw = indices.stream().mapToInt(Integer::intValue).toArray();
        objectList.setSelectedIndices(raw);
        objectList.ensureIndexIsVisible(raw[0]);
        return raw.length;
    }

    /**
     * Reads the current Editor selection and highlights matching objects in this selector.
     *
     * @return matched selected object IDs
     */
    public List<String> applyCurrentSelection() {
        final List<String> hostSelection = selectionReader.get();
        if (hostSelection == null || hostSelection.isEmpty()) {
            if (onEmptySelectionNotice != null) {
                onEmptySelectionNotice.run();
            }
            return List.of();
        }
        final int matched = selectObjectIds(hostSelection);
        if (matched == 0 && onEmptySelectionNotice != null) {
            onEmptySelectionNotice.run();
        }
        return selectedObjectIds();
    }

    /**
     * Sets the filter text (for tests or programmatic filtering).
     *
     * @param query filter text
     */
    public void setFilterText(final String query) {
        filterField.setText(query == null ? "" : query);
    }

    /**
     * Returns the visible item count after filtering.
     *
     * @return visible item count
     */
    public int visibleObjectCount() {
        return listModel.size();
    }

    private void applyFilter(final List<String> preserveIds) {
        final String query = filterField.getText().trim().toLowerCase(Locale.ROOT);
        final Set<String> preserve = new LinkedHashSet<>(preserveIds);
        listModel.clear();
        final List<Integer> restoredIndices = new ArrayList<>();
        for (final SelectableObject item : allObjects) {
            if (query.isEmpty()
                    || item.objectId().toLowerCase(Locale.ROOT).contains(query)
                    || item.displayName().toLowerCase(Locale.ROOT).contains(query)
                    || item.kind().name().toLowerCase(Locale.ROOT).contains(query)) {
                final int idx = listModel.size();
                listModel.addElement(item);
                if (preserve.contains(item.objectId())) {
                    restoredIndices.add(idx);
                }
            }
        }
        if (!restoredIndices.isEmpty()) {
            objectList.setSelectedIndices(
                    restoredIndices.stream().mapToInt(Integer::intValue).toArray());
        }
    }
}
