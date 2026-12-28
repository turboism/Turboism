package dev.turboism.ui.appearance.control;

import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.Component;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Fail-closed ingress from native deformer control-row renderer hooks. */
public final class NativeDeformerControlRowAppearanceBridge {
    private static final AtomicReference<Installed> INSTALLED = new AtomicReference<>();

    private NativeDeformerControlRowAppearanceBridge() {}

    /**
     * Entry point the instrumented host deformer control-row renderer calls after producing a row
     * component.
     *
     * <p>Fail-closed and never disruptive: it returns {@code component} unchanged when no bridge is
     * installed, when called off the Swing event dispatch thread, or when the provider has nothing to
     * style or restore, and any {@code Throwable} raised while resolving the row's deformer is swallowed
     * after restoring the original styling. A row whose deformer id cannot be determined triggers a
     * restore rather than a guess.
     *
     * @param component the component the host renderer produced; {@code null} is returned as-is
     * @param renderer the host renderer instance the selectors read the row source from
     * @param row the row index being rendered
     * @return {@code component}, styled where possible and otherwise untouched
     */
    public static Component afterRender(final Component component, final Object renderer, final int row) {
        if (component == null) return null;
        final Installed installed = INSTALLED.get();
        if (installed == null || !javax.swing.SwingUtilities.isEventDispatchThread()) return component;
        if (!installed.provider().hasWork(installed.generation())) return component;
        try {
            final String id = installed.selectors().deformerId(installed.types(), renderer, row);
            if (id == null) installed.provider().restoreRenderer(component);
            else installed.provider().apply(installed.generation(), id, component);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            installed.provider().restoreRenderer(component);
        }
        return component;
    }

    /**
     * Installs the single process-wide bridge, wiring the host renderer hook to a provider.
     *
     * <p>Exactly one installation may be live at a time; this is the guard against two runtimes or a
     * stale uninstall silently sharing the host hook.
     *
     * <p>The selectors' host coordinates are compiled into one {@link NativeBridgeReflection.HostTypes}
     * for this installation, so the hook never converts a name or loads a class per painted cell.
     *
     * @param generation the host generation this installation is bound to; must be positive
     * @param selectors reflective coordinates of the host renderer's row and deformer accessors; must
     *     not be {@code null}
     * @param provider the provider that applies and restores styling, closed on uninstall; must not be
     *     {@code null}
     * @throws IllegalArgumentException if {@code generation} is not positive
     * @throws IllegalStateException if a bridge is already installed
     * @throws NullPointerException if {@code selectors} or {@code provider} is {@code null}
     */
    public static void install(
            final long generation, final Selectors selectors, final DeformerControlRowAppearanceProvider provider) {
        if (generation <= 0) throw new IllegalArgumentException("generation must be positive");
        Objects.requireNonNull(selectors, "selectors");
        Objects.requireNonNull(provider, "provider");
        if (!INSTALLED.compareAndSet(
                null,
                new Installed(
                        generation,
                        selectors,
                        new NativeBridgeReflection.HostTypes(
                                selectors.hostClassLoader(),
                                selectors.rendererOwner(),
                                selectors.outerOwner(),
                                selectors.treeOwner(),
                                selectors.rowOwner(),
                                selectors.deformerSourceOwner()),
                        provider))) {
            throw new IllegalStateException("native deformer control-row bridge is already installed");
        }
    }

    /**
     * Removes the installed bridge and closes its provider, which restores every component the
     * provider had styled.
     *
     * <p>Idempotent — uninstalling when nothing is installed does nothing.
     */
    public static void uninstall() {
        final Installed installed = INSTALLED.getAndSet(null);
        if (installed != null) installed.provider().close();
    }

    static void clearForTesting() {
        uninstall();
    }

    private record Installed(
            long generation,
            Selectors selectors,
            NativeBridgeReflection.HostTypes types,
            DeformerControlRowAppearanceProvider provider) {}

    /**
     * Reflective coordinates of the host's deformer control-row internals: how to get from the
     * renderer to the row, from the row to its deformer, and from the deformer to its id string.
     * *
     * <p>All owner and member names are internal/binary names of host classes, and are validated only
     * for being non-blank — a name that does not match the running Editor build simply makes lookup
     * fail, which the bridge treats as "no id" rather than an error.
     *
     * @param rendererOwner internal name of the host renderer class the hook fires on
     * @param outerField field on the renderer holding its enclosing panel
     * @param outerOwner internal name of that enclosing panel's class
     * @param treeAccessorMethod static method taking the enclosing panel and returning the tree widget
     * @param treeOwner internal name of the tree widget's class
     * @param pathForRowMethod method on the tree widget mapping a row index to its path
     * @param rowOwner internal name of the row/path class that method returns
     * @param rowSourceMethod method on the row returning the model object it displays
     * @param deformerSourceOwner internal name of the host deformer class expected as that source
     * @param deformerIdMethod method on the deformer returning its id object
     * @param idStringMethod method on the id object returning the id as a string
     * @param hostClassLoader the loader host classes must come from, so foreign look-alike classes are
     *     ignored; must not be {@code null}
     */
    public record Selectors(
            String rendererOwner,
            String outerField,
            String outerOwner,
            String treeAccessorMethod,
            String treeOwner,
            String pathForRowMethod,
            String rowOwner,
            String rowSourceMethod,
            String deformerSourceOwner,
            String deformerIdMethod,
            String idStringMethod,
            ClassLoader hostClassLoader) {
        /**
         * Creates a new {@code Selectors} instance.
         *
         * @param rendererOwner the renderer owner
         * @param outerField the outer field
         * @param outerOwner the outer owner
         * @param treeAccessorMethod the tree accessor method
         * @param treeOwner the tree owner
         * @param pathForRowMethod the path for row method
         * @param rowOwner the row owner
         * @param rowSourceMethod the row source method
         * @param deformerSourceOwner the deformer source owner
         * @param deformerIdMethod the deformer id method
         * @param idStringMethod the id string method
         * @param hostClassLoader the host class loader
         */
        public Selectors {
            for (String value : new String[] {
                rendererOwner,
                outerField,
                outerOwner,
                treeAccessorMethod,
                treeOwner,
                pathForRowMethod,
                rowOwner,
                rowSourceMethod,
                deformerSourceOwner,
                deformerIdMethod,
                idStringMethod
            }) requireText(value);
            Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        }

        /**
         * Reads the deformer id the row at {@code row} displays, resolving every host member through
         * {@code types} instead of per-cell reflection.
         *
         * @param types this installation's compiled host coordinates
         * @param renderer the host renderer instance
         * @param row the row index being rendered
         * @return the id, or {@code null} when the row is not a readable deformer row
         * @throws ReflectiveOperationException when a resolved host member itself fails
         */
        String deformerId(final NativeBridgeReflection.HostTypes types, final Object renderer, final int row)
                throws ReflectiveOperationException {
            if (!types.exact(renderer, rendererOwner)) return null;
            final Object outer = types.field(renderer, outerField);
            if (!types.exact(outer, outerOwner)) return null;
            final Class<?> outerType = types.type(outerOwner);
            if (outerType == null) return null;
            final Object tree = types.staticOneArg(outerType, treeAccessorMethod, outer);
            if (!types.isTypeOrSuper(tree, treeOwner)) return null;
            final Object path = types.intArg(tree, pathForRowMethod, row);
            final Object rowValue = path == null ? null : types.zeroArg(path, "getLastPathComponent");
            if (!types.exact(rowValue, rowOwner)) return null;
            final Object source = types.zeroArg(rowValue, rowSourceMethod);
            if (!types.isTypeOrSuper(source, deformerSourceOwner)) return null;
            final Object id = types.zeroArg(source, deformerIdMethod);
            final Object value = id == null ? null : types.zeroArg(id, idStringMethod);
            return value instanceof String text && !text.isBlank() ? text : null;
        }

        private static void requireText(final String value) {
            Objects.requireNonNull(value, "selector");
            if (value.isBlank()) throw new IllegalArgumentException("selector must not be blank");
        }
    }
}
