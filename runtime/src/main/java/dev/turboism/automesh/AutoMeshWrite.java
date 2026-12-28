package dev.turboism.automesh;

import java.util.List;
import java.util.Objects;

/**
 * One confirmed selection and the layout every target receives.
 *
 * <p>The targets are the very host objects the funnel delivered, and the layouts are the plugin
 * results in the same order. One request is one Editor Undo entry, so the writer must either
 * replace every target or leave every target untouched.</p>
 *
 * @param undoLabel the label one Undo entry carries
 * @param targets the resolved targets, in selection order
 * @param layouts the plugin layout of each target, in the same order
 * @param <T> the element or value type
 */
public record AutoMeshWrite<T extends AutoMeshTarget>(
        String undoLabel, List<T> targets, List<AutoMeshWriteLayout> layouts) {

    /**
     * Creates a new {@code AutoMeshWrite} instance.
     *
     * @param undoLabel the undo label
     * @param targets the targets
     * @param layouts the layouts
     */
    public AutoMeshWrite {
        undoLabel = Objects.requireNonNull(undoLabel, "undoLabel");
        targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        layouts = List.copyOf(Objects.requireNonNull(layouts, "layouts"));
        if (targets.size() != layouts.size()) {
            throw new IllegalArgumentException("every resolved target needs exactly one layout");
        }
    }
}
