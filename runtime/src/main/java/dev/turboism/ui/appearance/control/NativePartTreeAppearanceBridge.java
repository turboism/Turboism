package dev.turboism.ui.appearance.control;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import java.awt.Component;
import java.awt.Container;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;

/** Fail-closed ingress from exact-version native Part-tree renderer hooks. */
public final class NativePartTreeAppearanceBridge {
    private static final AtomicReference<Callback> CALLBACK = new AtomicReference<>();
    private static final AtomicReference<PartTreeControlAppearanceProvider> PROVIDER = new AtomicReference<>();

    private NativePartTreeAppearanceBridge() {}

    /**
     * Entry point the instrumented host Part-tree renderer calls after producing a row component.
     *
     * <p>Fail-closed and never disruptive: returns {@code component} unchanged when no bridge is
     * installed or when called off the Swing event dispatch thread, and swallows any {@code Throwable}
     * the callback raises. Only a {@code JLabel}, or a container whose first child is one, is styled.
     *
     * @param component the component the host renderer produced; {@code null} is returned as-is
     * @param value the host tree node the selectors resolve a part, deformer or art mesh from
     * @return {@code component}, styled where possible and otherwise untouched
     */
    public static Component afterRender(final Component component, final Object value) {
        if (component == null) return null;
        final Callback callback = CALLBACK.get();
        if (callback == null || !javax.swing.SwingUtilities.isEventDispatchThread()) return component;
        try {
            return Objects.requireNonNullElse(callback.apply(component, value), component);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return component;
        }
    }

    /**
     * Installs the single process-wide bridge, wiring the host renderer hook to a provider.
     *
     * <p>Exactly one installation may be live at a time. A node whose backing object cannot be
     * classified restores the provider's styling rather than leaving a stale colour behind.
     *
     * <p>The selectors' host coordinates are compiled into one {@link NativeBridgeReflection.HostTypes}
     * for this installation, so the hook never converts a name or loads a class per painted cell, and a
     * provider with nothing to style or restore is consulted without any host reflection at all.
     *
     * @param hostGeneration the host generation styling is applied under
     * @param selectors reflective coordinates of the host node and source accessors; must not be
     *     {@code null}
     * @param provider the provider that applies and restores styling, closed on uninstall; must not be
     *     {@code null}
     * @throws IllegalStateException if a bridge is already installed
     * @throws NullPointerException if {@code selectors} or {@code provider} is {@code null}
     */
    public static void install(
            final long hostGeneration, final Selectors selectors, final PartTreeControlAppearanceProvider provider) {
        Objects.requireNonNull(selectors, "selectors");
        Objects.requireNonNull(provider, "provider");
        final NativeBridgeReflection.HostTypes types = new NativeBridgeReflection.HostTypes(
                selectors.hostClassLoader(),
                selectors.nodeOwner(),
                selectors.partSourceOwner(),
                selectors.deformerSourceOwner(),
                selectors.artMeshSourceOwner());
        PROVIDER.set(provider);
        install((component, value) -> {
            if (!provider.hasWork(hostGeneration)) return component;
            final Component label = label(component);
            if (label == null) return component;
            try {
                final Selectors.Part part = selectors.part(types, value);
                if (part == null) provider.restoreRenderer(label);
                else provider.apply(hostGeneration, part.id(), part.folder(), part.kind(), label);
            } catch (ReflectiveOperationException ignored) {
                provider.restoreRenderer(label);
            }
            return component;
        });
    }

    static void install(final Callback callback) {
        if (!CALLBACK.compareAndSet(null, Objects.requireNonNull(callback, "callback"))) {
            throw new IllegalStateException("native Part appearance bridge is already installed");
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
        final PartTreeControlAppearanceProvider provider = PROVIDER.getAndSet(null);
        if (provider != null) provider.close();
    }

    static void clearForTesting() {
        uninstall();
    }

    private static Component label(final Component component) {
        if (component instanceof JLabel) return component;
        if (component instanceof Container container
                && container.getComponentCount() > 0
                && container.getComponent(0) instanceof JLabel label) return label;
        return null;
    }

    @FunctionalInterface
    interface Callback {
        Component apply(Component component, Object value);
    }

    /**
     * Reflective coordinates of the host's Part-tree internals: how to get from a tree node to the
     * part, deformer or art mesh it displays, and from that to its id string.
     *
     * <p>Node and source classes are matched by type or supertype and must come from
     * {@code hostClassLoader}, so a look-alike class from another loader is ignored. *
     * <p>All owner and member names are internal/binary names of host classes, and are validated only
     * for being non-blank — a name that does not match the running Editor build simply makes lookup
     * fail, which the bridge treats as "no id" rather than an error.
     *
     * @param nodeOwner internal name of the host tree-node class the hook receives
     * @param nodeSourceMethod method on a node returning the model object it displays
     * @param partSourceOwner internal name of the host part class, resolving to the PART palette
     * @param deformerSourceOwner internal name of the host deformer class, resolving to DEFORMER_PART
     * @param artMeshSourceOwner internal name of the host art-mesh class, also resolving to
     *     DEFORMER_PART
     * @param partIdMethod method on a source returning its id object
     * @param idStringMethod method on an id object returning the id as a string
     * @param childrenMethod method on a source returning its children; kept so the verified selector
     *     manifest and existing installations stay unchanged, but no longer read per cell because
     *     {@code folder} is not consumed by {@link PartTreeControlAppearanceProvider}
     * @param hostClassLoader the loader host classes must come from; must not be {@code null}
     */
    public record Selectors(
            String nodeOwner,
            String nodeSourceMethod,
            String partSourceOwner,
            String deformerSourceOwner,
            String artMeshSourceOwner,
            String partIdMethod,
            String idStringMethod,
            String childrenMethod,
            ClassLoader hostClassLoader) {
        /**
         * Creates a new {@code Selectors} instance.
         *
         * @param nodeOwner the node owner
         * @param nodeSourceMethod the node source method
         * @param partSourceOwner the part source owner
         * @param deformerSourceOwner the deformer source owner
         * @param artMeshSourceOwner the art mesh source owner
         * @param partIdMethod the part id method
         * @param idStringMethod the id string method
         * @param childrenMethod the children method
         * @param hostClassLoader the host class loader
         */
        public Selectors {
            Requirements.text(nodeOwner, "nodeOwner");
            Requirements.text(nodeSourceMethod, "nodeSourceMethod");
            Requirements.text(partSourceOwner, "partSourceOwner");
            Requirements.text(deformerSourceOwner, "deformerSourceOwner");
            Requirements.text(artMeshSourceOwner, "artMeshSourceOwner");
            Requirements.text(partIdMethod, "partIdMethod");
            Requirements.text(idStringMethod, "idStringMethod");
            Requirements.text(childrenMethod, "childrenMethod");
            Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        }

        /** Row source kind: parts resolve the PART palette; deformers and art meshes share DEFORMER_PART. */
        public enum SourceKind {
            /** Part. */
            PART,
            /** Deformer. */
            DEFORMER,
            /** Art mesh. */
            ART_MESH
        }

        /**
         * Classifies one host tree node and reads the id it displays, resolving every host member
         * through {@code types} instead of per-cell reflection.
         *
         * @param types this installation's compiled host coordinates
         * @param node the host tree node
         * @return the classified node, or {@code null} when it is not a readable part-tree row
         * @throws ReflectiveOperationException when a resolved host member itself fails
         */
        Part part(final NativeBridgeReflection.HostTypes types, final Object node) throws ReflectiveOperationException {
            if (!types.isTypeOrSuper(node, nodeOwner)) return null;
            final Object source = types.zeroArg(node, nodeSourceMethod);
            if (source == null) return null;
            final SourceKind kind;
            if (types.isTypeOrSuper(source, partSourceOwner)) {
                kind = SourceKind.PART;
            } else if (types.isTypeOrSuper(source, deformerSourceOwner)) {
                kind = SourceKind.DEFORMER;
            } else if (types.isTypeOrSuper(source, artMeshSourceOwner)) {
                kind = SourceKind.ART_MESH;
            } else {
                return null;
            }
            final Object id = types.zeroArg(source, partIdMethod);
            final Object value = id == null ? null : types.zeroArg(id, idStringMethod);
            if (!(value instanceof String text) || text.isBlank()) return null;
            // The provider ignores folder-ness, so the verified children accessor is no longer called.
            return new Part(text, false, kind);
        }

        record Part(String id, boolean folder, SourceKind kind) {}
    }
}
