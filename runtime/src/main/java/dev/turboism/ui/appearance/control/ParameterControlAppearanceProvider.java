package dev.turboism.ui.appearance.control;

import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns long-lived parameter-row bindings and transient native palette entries. */
public final class ParameterControlAppearanceProvider implements AutoCloseable {
    /** Which kind of parameter-palette row a binding styles. */
    public enum Kind {
        /** A single parameter row, styled with the PARAMETER palette. */
        PARAMETER,
        /** A parameter folder row, styled with the PARAMETER_GROUP palette. */
        FOLDER
    }

    private final PaletteAppearanceCoordinator coordinator;
    private final NativeStyleTracker styles = new NativeStyleTracker();
    private final NativeRowActionTracker rowActions = new NativeRowActionTracker();
    private final ParameterEditingTracker editing = new ParameterEditingTracker();
    private final Map<Component, Binding> bindings = new WeakHashMap<>();
    private final Registration changeSubscription;
    private final AtomicBoolean reapplyPending = new AtomicBoolean();
    private volatile long hostGeneration;

    public ParameterControlAppearanceProvider(
            final long hostGeneration, final PaletteAppearanceCoordinator coordinator) {
        if (hostGeneration <= 0) throw new IllegalArgumentException("hostGeneration must be positive");
        this.hostGeneration = hostGeneration;
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.changeSubscription = coordinator.onChange(this::reapply);
    }

    /**
     * Registers one parameter or folder row label for styling and applies its palette entry
     * immediately.
     *
     * <p>Bindings are long-lived but hold the component only weakly, so a row the host discards is
     * dropped at the next reapply rather than leaked. Re-binding the same component replaces its
     * previous binding. Must be called on the Swing event dispatch thread; off the EDT the call is a
     * silent no-op and nothing is bound.
     *
     * @param kind whether the row is a single parameter or a parameter folder, selecting the PARAMETER
     *     or PARAMETER_GROUP palette; must not be {@code null}
     * @param id the parameter or group id used as the palette lookup key; must not be {@code null}
     * @param component the label component to style; must not be {@code null}
     * @throws NullPointerException if any argument is {@code null}
     */
    public void bind(final Kind kind, final String id, final Component component) {
        bind(kind, id, component, null);
    }

    void bindParameter(final String id, final Component component, final Object row, final boolean secondary) {
        bind(Kind.PARAMETER, id, component, coordinator.parameterEditors(row, secondary));
    }

    void bind(final Kind kind, final String id, final Component component, final ParameterEditorControls controls) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(component, "component");
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) return;
        bindings.put(component, new Binding(kind, id, controls == null ? null : new WeakControls(controls)));
        coordinator.bindParameterControl(kind == Kind.FOLDER, id, component);
        apply(kind, id, component, controls);
    }

    /**
     * Restores every tracked component to its original styling and re-applies the current palette to
     * all live bindings, dropping bindings whose component has been garbage collected.
     *
     * <p>Invoked automatically whenever the coordinator reports a palette change. Safe to call from
     * any thread: off the event dispatch thread the work is posted with {@code invokeLater} rather
     * than run inline, so it may not have taken effect when this returns.
     */
    public void reapply() {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            reapplyPending.set(false);
            runReapply();
            return;
        }
        if (!reapplyPending.compareAndSet(false, true)) return;
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (reapplyPending.compareAndSet(true, false)) {
                runReapply();
            }
        });
    }

    private void runReapply() {
        styles.restoreAll();
        rowActions.restoreAll();
        editing.restoreAll();
        if (hostGeneration > 0) coordinator.replayParameterRows();
        for (Map.Entry<Component, Binding> entry : bindings.entrySet()) {
            final Component component = entry.getKey();
            if (component == null) continue;
            final Binding binding = entry.getValue();
            apply(
                    binding.kind(),
                    binding.id(),
                    component,
                    binding.controls() == null ? null : binding.controls().get());
        }
    }

    private void apply(
            final Kind kind, final String id, final Component component, final ParameterEditorControls controls) {
        final PaletteAppearanceCoordinator.Palette palette = kind == Kind.FOLDER
                ? PaletteAppearanceCoordinator.Palette.PARAMETER_GROUP
                : PaletteAppearanceCoordinator.Palette.PARAMETER;
        final var rowAction = coordinator.resolveLeadingAction(hostGeneration, palette, id);
        editing.apply(
                component,
                controls,
                rowAction
                        .map(dev.turboism.sdk.ui.appearance.PaletteRowAction::editingDisabled)
                        .orElse(false),
                rowAction
                        .map(dev.turboism.sdk.ui.appearance.PaletteRowAction::tooltip)
                        .orElse(null));
        rowActions.apply(component, rowAction, coordinator);
        styles.apply(component, coordinator.resolveCurrent(hostGeneration, palette, id));
    }

    @Override
    public void close() {
        hostGeneration = 0;
        changeSubscription.close();
        final Runnable action = () -> {
            reapplyPending.set(false);
            styles.restoreAll();
            rowActions.restoreAll();
            editing.restoreAll();
            for (Component component : bindings.keySet()) {
                if (component != null) {
                    coordinator.unbindParameterControl(component);
                }
            }
            bindings.clear();
        };
        if (javax.swing.SwingUtilities.isEventDispatchThread()) action.run();
        else javax.swing.SwingUtilities.invokeLater(action);
    }

    private record Binding(Kind kind, String id, WeakControls controls) {}

    private record WeakControls(
            WeakReference<javax.swing.JComponent> row,
            WeakReference<javax.swing.JComponent> drag,
            WeakReference<javax.swing.JComponent> value) {
        WeakControls(ParameterEditorControls controls) {
            this(
                    new WeakReference<>(controls.row()),
                    new WeakReference<>(controls.drag()),
                    new WeakReference<>(controls.value()));
        }

        ParameterEditorControls get() {
            final var r = row.get();
            final var d = drag.get();
            final var v = value.get();
            return r == null
                            || d == null
                            || v == null
                            || !javax.swing.SwingUtilities.isDescendingFrom(d, r)
                            || !javax.swing.SwingUtilities.isDescendingFrom(v, r)
                    ? null
                    : new ParameterEditorControls(r, d, v);
        }
    }
}
