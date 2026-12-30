package dev.turboism.test.fake;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fake Cubism selection state. No real Cubism classes are used.
 */
public final class FakeCubismSelection {

    private String kind;
    private final ObservableSelectedIds selectedIds = new ObservableSelectedIds();
    private Runnable changeListener = () -> {};

    /** Creates an empty selection with an empty kind string. */
    public FakeCubismSelection() {
        this.kind = "";
    }

    /**
     * Creates an empty selection with the given kind label.
     *
     * @param kind selection kind label
     */
    public FakeCubismSelection(String kind) {
        this.kind = kind;
    }

    /**
     * Returns the selection kind label.
     *
     * @return selection kind
     */
    public String getKind() {
        return kind;
    }

    /**
     * Updates the selection kind label and notifies the change listener if it changed.
     *
     * @param kind new selection kind
     */
    public void setKind(String kind) {
        if (!Objects.equals(this.kind, kind)) {
            this.kind = kind;
            changeListener.run();
        }
    }

    /**
     * Returns the observable list of selected identifiers.
     *
     * @return selected object IDs
     */
    public List<String> getSelectedIds() {
        return selectedIds;
    }

    /**
     * Adds an identifier to the selection if not already present.
     *
     * @param id identifier to select
     */
    public void select(String id) {
        if (!selectedIds.contains(id)) {
            selectedIds.add(id);
        }
    }

    /**
     * Removes an identifier from the selection.
     *
     * @param id identifier to deselect
     */
    public void deselect(String id) {
        selectedIds.remove(id);
    }

    /** Clears all selected identifiers. */
    public void clear() {
        selectedIds.clear();
    }

    /**
     * Checks whether the given identifier is currently selected.
     *
     * @param id identifier to check
     * @return {@code true} if selected
     */
    public boolean isSelected(String id) {
        return selectedIds.contains(id);
    }

    void setChangeListener(Runnable changeListener) {
        this.changeListener = Objects.requireNonNull(changeListener, "changeListener");
    }

    private final class ObservableSelectedIds extends ArrayList<String> {

        @Override
        public boolean add(String id) {
            final boolean changed = super.add(id);
            if (changed) {
                changeListener.run();
            }
            return changed;
        }

        @Override
        public boolean remove(Object id) {
            final boolean changed = super.remove(id);
            if (changed) {
                changeListener.run();
            }
            return changed;
        }

        @Override
        public void clear() {
            if (!isEmpty()) {
                super.clear();
                changeListener.run();
            }
        }
    }
}
