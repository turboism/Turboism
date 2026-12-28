package dev.turboism.ui.appearance.control;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import java.awt.Component;
import java.awt.Container;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;

/** Runtime-owned, fail-closed ingress from the verified native deformer renderer hook. */
public final class NativeDeformerTreeAppearanceBridge {

    private static final AtomicReference<Callback> CALLBACK = new AtomicReference<>();
    private static final AtomicReference<DeformerTreeControlAppearanceProvider> PROVIDER = new AtomicReference<>();

    private NativeDeformerTreeAppearanceBridge() {}

    /**
     * Entry point the instrumented host deformer-tree renderer calls after producing a row component.
     *
     * <p>Fail-closed and never disruptive: returns {@code component} unchanged when no bridge is
     * installed or when called off the Swing event dispatch thread, and swallows any {@code Throwable}
     * the callback raises. Only a {@code JLabel}, or a container whose first child is one, is styled;
     * anything else is passed through untouched.
     *
     * @param component the component the host renderer produced; {@code null} is returned as-is
     * @param value the host row value the selectors resolve a deformer id from
     * @param selected whether the host is rendering the row as selected
     * @param focused whether the host is rendering the row as focused
     * @return {@code component}, styled where possible and otherwise untouched
     */
    public static Component afterRender(
            final Component component, final Object value, final boolean selected, final boolean focused) {
        if (component == null) return null;
        final Callback callback = CALLBACK.get();
        if (callback == null || !javax.swing.SwingUtilities.isEventDispatchThread()) return component;
        try {
            return Objects.requireNonNullElse(callback.apply(component, value, selected, focused), component);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return component;
        }
    }

    /**
     * Installs the single process-wide bridge, wiring the host renderer hook to a provider.
     *
     * <p>Exactly one installation may be live at a time. A row whose deformer id cannot be resolved
     * restores the provider's styling rather than leaving a stale colour behind.
     *
     * <p>The selectors' host coordinates are compiled into one {@link NativeBridgeReflection.HostTypes}
     * for this installation, so the hook never converts a name or loads a class per painted cell, and a
     * provider with nothing to style or restore is consulted without any host reflection at all.
     *
     * @param hostGeneration the host generation styling is applied under
     * @param selectors reflective coordinates of the host row and deformer accessors; must not be
     *     {@code null}
     * @param provider the provider that applies and restores styling, closed on uninstall; must not be
     *     {@code null}
     * @throws IllegalStateException if a bridge is already installed
     * @throws NullPointerException if {@code selectors} or {@code provider} is {@code null}
     */
    public static void install(
            final long hostGeneration,
            final Selectors selectors,
            final DeformerTreeControlAppearanceProvider provider) {
        Objects.requireNonNull(selectors, "selectors");
        Objects.requireNonNull(provider, "provider");
        final NativeBridgeReflection.HostTypes types = new NativeBridgeReflection.HostTypes(
                selectors.hostClassLoader(),
                selectors.rowSourceOwner(),
                selectors.deformerSourceOwner(),
                selectors.artMeshSourceOwner());
        PROVIDER.set(provider);
        install((component, value, selected, focused) -> {
            if (!provider.hasWork(hostGeneration)) return component;
            final Component label = label(component);
            if (label == null) return component;
            try {
                final String deformerId = selectors.deformerId(types, value);
                if (deformerId != null) provider.apply(hostGeneration, deformerId, label, selected, focused);
                else provider.restoreRenderer(label);
            } catch (ReflectiveOperationException ignored) {
                provider.restoreRenderer(label);
            }
            return component;
        });
    }

    static void install(final Callback callback) {
        if (!CALLBACK.compareAndSet(null, Objects.requireNonNull(callback, "callback"))) {
            throw new IllegalStateException("native deformer appearance bridge is already installed");
        }
    }

    /**
     * Detaches the host hook and closes the installed provider, restoring every component it had
     * styled.
     *
     * <p>Idempotent — uninstalling when nothing is installed does nothing.
     */
    public static void uninstall() {
        CALLBACK.set(null);
        final DeformerTreeControlAppearanceProvider provider = PROVIDER.getAndSet(null);
        if (provider != null) provider.close();
    }

    static void clearForTesting() {
        uninstall();
    }

    private static Component label(final Component component) {
        if (component instanceof JLabel) return component;
        if (component instanceof Container container
                && container.getComponentCount() > 0
                && container.getComponent(0) instanceof JLabel label) {
            return label;
        }
        return null;
    }

    @FunctionalInterface
    interface Callback {
        Component apply(Component component, Object value, boolean selected, boolean focused);
    }

    /**
     * Reflective coordinates of the host's deformer-tree internals: how to get from a tree row to the
     * deformer or art mesh it displays, and from that to its id string.
     * *
     * <p>All owner and member names are internal/binary names of host classes, and are validated only
     * for being non-blank — a name that does not match the running Editor build simply makes lookup
     * fail, which the bridge treats as "no id" rather than an error.
     *
     * @param rowSourceOwner internal name of the host row class the hook receives
     * @param rowSourceMethod method on the row returning the model object it displays
     * @param deformerSourceOwner internal name of the host deformer class a source may be
     * @param deformerIdMethod method on the deformer returning its id object
     * @param artMeshSourceOwner internal name of the host art-mesh class a source may instead be
     * @param artMeshIdMethod method on the art mesh returning its id object
     * @param idStringMethod method on the id object returning the id as a string
     * @param hostClassLoader the loader host classes must come from, so foreign look-alike classes are
     *     ignored; must not be {@code null}
     */
    public record Selectors(
            String rowSourceOwner,
            String rowSourceMethod,
            String deformerSourceOwner,
            String deformerIdMethod,
            String artMeshSourceOwner,
            String artMeshIdMethod,
            String idStringMethod,
            ClassLoader hostClassLoader) {
        /**
         * Creates a new {@code Selectors} instance.
         *
         * @param rowSourceOwner the row source owner
         * @param rowSourceMethod the row source method
         * @param deformerSourceOwner the deformer source owner
         * @param deformerIdMethod the deformer id method
         * @param artMeshSourceOwner the art mesh source owner
         * @param artMeshIdMethod the art mesh id method
         * @param idStringMethod the id string method
         * @param hostClassLoader the host class loader
         */
        public Selectors {
            Requirements.text(rowSourceOwner, "rowSourceOwner");
            Requirements.text(rowSourceMethod, "rowSourceMethod");
            Requirements.text(deformerSourceOwner, "deformerSourceOwner");
            Requirements.text(deformerIdMethod, "deformerIdMethod");
            Requirements.text(artMeshSourceOwner, "artMeshSourceOwner");
            Requirements.text(artMeshIdMethod, "artMeshIdMethod");
            Requirements.text(idStringMethod, "idStringMethod");
            Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        }

        /**
         * Reads the deformer or art-mesh id the row displays, resolving every host member through
         * {@code types} instead of per-cell reflection.
         *
         * @param types this installation's compiled host coordinates
         * @param row the host row value
         * @return the id, or {@code null} when the row is not a readable deformer or art-mesh row
         * @throws ReflectiveOperationException when a resolved host member itself fails
         */
        String deformerId(final NativeBridgeReflection.HostTypes types, final Object row)
                throws ReflectiveOperationException {
            if (!types.exact(row, rowSourceOwner)) return null;
            final Object source = types.declaredZeroArg(row, rowSourceMethod);
            if (source == null) return null;
            if (types.isTypeOrSuper(source, deformerSourceOwner)) {
                return types.idString(source, deformerIdMethod, idStringMethod);
            }
            if (types.isTypeOrSuper(source, artMeshSourceOwner)) {
                return types.idString(source, artMeshIdMethod, idStringMethod);
            }
            return null;
        }
    }
}
