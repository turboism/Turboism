package dev.turboism.ui.appearance.control;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** Reads parameter rows and nested folder widgets through exact verified Editor selectors. */
public final class VerifiedParameterRowSource implements Supplier<Iterable<?>> {
    private static final String GROUP_LAYOUT = "cubism.editor-model.parameter-group-row.layout";
    private final VerifiedMemberResolver resolver;
    private GeneratedParameterAppearanceCallSites callSites;

    /**
     * Creates a new {@code VerifiedParameterRowSource} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedParameterRowSource(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public Iterable<?> get() {
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) return List.of();
        final List<Object> rows = new ArrayList<>();
        try {
            final GeneratedParameterAppearanceCallSites sites = callSites();
            final VerifiedMethodCallSite appInstance = sites.appControllerInstance();
            if (appInstance == null) return List.of();
            final Object app = appInstance.invokeStatic();
            final Object frame = next(sites.appControllerMainFrame(), app);
            final Object palette = next(sites.mainFrameParameterPalette(), frame);
            final Object view = next(sites.parameterPaletteView(), palette);
            final Object operation = next(sites.parameterPaletteViewOperation(), view);
            final Object parameters = next(sites.parameterOperationRows(), operation);
            if (parameters instanceof Iterable<?> iterable) iterable.forEach(rows::add);
            final Object layout = next(sites.parameterOperationRowLayout(), operation);
            if (layout != null) collectLayoutRows(sites, layout, rows);
        } catch (RuntimeException ignored) {
            // A document or palette may not be ready; a later appearance change retries.
        }
        return List.copyOf(rows);
    }

    private GeneratedParameterAppearanceCallSites callSites() {
        if (callSites == null) {
            callSites = GeneratedParameterAppearanceCallSites.bind(resolver);
        }
        return callSites;
    }

    private void collectLayoutRows(
            final GeneratedParameterAppearanceCallSites sites, final Object root, final List<Object> rows) {
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        visited.addAll(rows);
        final ArrayDeque<Object> layouts = new ArrayDeque<>();
        final Set<Object> visitedLayouts = Collections.newSetFromMap(new IdentityHashMap<>());
        final String groupOwner =
                resolver.verifiedSelector(GROUP_LAYOUT).ownerInternalName().replace('/', '.');
        layouts.add(root);
        while (!layouts.isEmpty()) {
            final Object layout = layouts.removeFirst();
            if (!visitedLayouts.add(layout)) continue;
            final Object children = next(sites.parameterRowContainerChildren(), layout);
            if (!(children instanceof Iterable<?> iterable)) continue;
            for (Object child : iterable) {
                if (child == null) continue;
                if (visited.add(child)) rows.add(child);
                if (child.getClass().getName().equals(groupOwner)) {
                    final Object nested = next(sites.parameterGroupRowLayout(), child);
                    if (nested != null) layouts.add(nested);
                }
            }
        }
    }

    private static Object next(final VerifiedMethodCallSite site, final Object target) {
        return target == null || site == null ? null : site.invoke(target);
    }
}
