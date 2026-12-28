package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/** Verified exact-class and polymorphic-fallback native history decoder registry. */
public final class NativeHistoryDecoderRegistry implements AutoCloseable {

    @FunctionalInterface
    interface ExactRouteRegistrar {
        void register(String classAlias, Set<String> requiredAliases, NativeHistoryDecoder handler);
    }

    private record ExactRoute(String classAlias, Set<String> requiredAliases, NativeHistoryDecoder handler) {}

    private record ResolverBinding(Map<String, ExactRoute> routes, HistoryDecoderCallSites handles) {}

    private final GroupUndoDecoder group = new GroupUndoDecoder();
    private final SelectionUndoDecoder selection = new SelectionUndoDecoder();
    private final KeyFormGridUndoDecoder keyFormGrid = new KeyFormGridUndoDecoder();
    private final PartMembershipDecoder partMembership = new PartMembershipDecoder();
    private final AddOrRemoveDecoder addOrRemove = new AddOrRemoveDecoder();
    private final PropertyUndoDecoder property = new PropertyUndoDecoder();
    private final SimpleUndoDecoder simple = new SimpleUndoDecoder();
    private final ListUndoDecoder list = new ListUndoDecoder();
    private final MorphTargetUndoDecoder morphTarget = new MorphTargetUndoDecoder();
    private final FormAnimationUndoDecoder formAnimation = new FormAnimationUndoDecoder();
    private final TextureAtlasUpdateUndoDecoder atlasUpdate = new TextureAtlasUpdateUndoDecoder();
    private final ParamCtrlElementUndoDecoder paramCtrlElement = new ParamCtrlElementUndoDecoder();
    private final DeformerToolUndoDecoder deformerTool = new DeformerToolUndoDecoder();
    private final BrushAndExtensionUndoDecoder brushAndExtension = new BrushAndExtensionUndoDecoder();
    private final GenericUndoableDecoder genericUndoable = new GenericUndoableDecoder();
    private final Map<VerifiedMemberResolver, ResolverBinding> exactDispatchCache = new WeakHashMap<>();

    /**
     * Decodes one exact native history entry through independently authorized families.
     *
     * @param resolver the resolver
     * @param entry the entry
     * @param label the label
     * @return the decode
     */
    public NativeHistoryDecodeResult decode(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        return decode(resolver, entry, label, false);
    }

    /**
     * Decodes one exact native history entry, optionally admitting a live-target post-state read.
     *
     * @param livePostStateAllowed whether the caller has proved that this entry is still the undo
     *     manager's current tip, so no later edit has overwritten its result. It stays false for
     *     the history projection, which decodes entries at any cursor position.
     * @param resolver the resolver
     * @param entry the entry
     * @param label the label
     * @return the decode
     */
    public NativeHistoryDecodeResult decode(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final boolean livePostStateAllowed) {
        final VerifiedMemberResolver verifiedResolver = Objects.requireNonNull(resolver, "resolver");
        final Object verifiedEntry = Objects.requireNonNull(entry, "entry");
        final String verifiedLabel = Objects.requireNonNull(label, "label");
        final ResolverBinding binding = resolverBinding(verifiedResolver);
        return HistoryDecoderCallSites.runWithScope(
                verifiedResolver,
                binding.handles(),
                handles -> decode(
                        verifiedEntry,
                        verifiedLabel,
                        new NativeHistoryDecodeContext(verifiedResolver, livePostStateAllowed, handles),
                        0));
    }

    @Override
    public void close() {
        final java.util.List<HistoryDecoderCallSites> toClose;
        synchronized (exactDispatchCache) {
            toClose = new java.util.ArrayList<>(exactDispatchCache.size());
            for (final ResolverBinding binding : exactDispatchCache.values()) {
                if (binding != null && binding.handles() != null) {
                    toClose.add(binding.handles());
                }
            }
            exactDispatchCache.clear();
        }
        for (final HistoryDecoderCallSites handles : toClose) {
            handles.close();
        }
    }

    NativeHistoryDecodeResult decode(
            final Object entry, final String label, final NativeHistoryDecodeContext context, final int depth) {
        final VerifiedMemberResolver resolver = context.resolver();
        if (HistoryDecoderCallSites.current(resolver) != null) {
            return decodeInScope(entry, label, context, depth);
        }
        return HistoryDecoderCallSites.runWithScope(
                resolver, context.handles(), ignored -> decodeInScope(entry, label, context, depth));
    }

    private NativeHistoryDecodeResult decodeInScope(
            final Object entry, final String label, final NativeHistoryDecodeContext context, final int depth) {
        if (!context.enter(entry, depth)) {
            return NativeHistoryDecodeResult.unsupported("history.detail.node-or-depth-limit");
        }
        final VerifiedMemberResolver resolver = context.resolver();
        try {
            final Class<?> entryClass = entry.getClass();
            if (entryClass.getClassLoader() == resolver.hostClassLoader()) {
                final ExactRoute route = exactDispatchTable(resolver).get(entryClass.getName());
                if (route != null && authorized(resolver, route.requiredAliases())) {
                    return route.handler().decode(entry, label, context, depth, this);
                }
            }
            // Polymorphic fallback tier 1: unrecognized Undo_AddOrRemove subclasses.
            if (addOrRemove.supportsPolymorphic(resolver, entry)) {
                return addOrRemove.decodePolymorphic(entry, label, context);
            }
            // Polymorphic fallback tier 2: generic ACUndoable entries (LambdaUndo, LocalSimpleUndoImpl,
            // CustomObjectEmptyUndo, and unknown future ACUndoable subclasses).
            if (genericUndoable.supports(resolver, entry)) {
                return genericUndoable.decode(entry, label, context, depth, this);
            }
            return NativeHistoryDecodeResult.unsupported("history.detail.class-unsupported");
        } catch (RuntimeException failure) {
            return NativeHistoryDecodeResult.failed("history.detail.decoder-failed");
        }
    }

    Map<String, ExactRoute> exactDispatchTable(final VerifiedMemberResolver resolver) {
        return resolverBinding(resolver).routes();
    }

    private ResolverBinding resolverBinding(final VerifiedMemberResolver resolver) {
        synchronized (exactDispatchCache) {
            final ResolverBinding cached = exactDispatchCache.get(resolver);
            if (cached != null && !cached.handles().isClosed()) {
                return cached;
            }
        }
        final Map<String, ExactRoute> builtRoutes = buildExactDispatchTable(resolver);
        final HistoryDecoderCallSites builtHandles = HistoryDecoderCallSites.open(resolver);
        final ResolverBinding built = new ResolverBinding(builtRoutes, builtHandles);
        synchronized (exactDispatchCache) {
            final ResolverBinding existing = exactDispatchCache.get(resolver);
            if (existing != null && !existing.handles().isClosed()) {
                builtHandles.close();
                return existing;
            }
            exactDispatchCache.put(resolver, built);
            return built;
        }
    }

    private Map<String, ExactRoute> buildExactDispatchTable(final VerifiedMemberResolver resolver) {
        final Map<String, ExactRoute> routes = new HashMap<>();
        final ExactRouteRegistrar registrar = (classAlias, requiredAliases, handler) -> {
            if (!hasAllAliases(resolver, requiredAliases) || !resolver.hasAlias(classAlias)) {
                return;
            }
            final StaticSelector selector = resolver.verifiedSelector(classAlias);
            if (selector.kind() != StaticSelector.Kind.CLASS) {
                return;
            }
            final String className = selector.ownerInternalName().replace('/', '.');
            final ExactRoute existing =
                    routes.putIfAbsent(className, new ExactRoute(classAlias, requiredAliases, handler));
            if (existing != null) {
                throw new IllegalStateException("Duplicate exact native history decoder route for "
                        + className
                        + ": "
                        + existing.classAlias()
                        + " vs "
                        + classAlias);
            }
        };

        registrar.register(
                "cubism.editor-history.semantic.group.class",
                EditorHistorySemanticSelectorContract.GROUP_REQUIRED_ALIASES,
                group);
        selection.registerExactRoutes(registrar);
        keyFormGrid.registerExactRoutes(registrar);
        partMembership.registerExactRoutes(registrar);
        addOrRemove.registerExactRoutes(registrar);
        registrar.register(
                "cubism.editor-history.semantic.property.class",
                EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES,
                property);
        registrar.register(
                "cubism.editor-history.semantic.simple.class",
                EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES,
                simple);
        registrar.register(
                "cubism.editor-history.semantic.list.class",
                EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES,
                list);
        morphTarget.registerExactRoutes(registrar);
        formAnimation.registerExactRoutes(registrar);
        atlasUpdate.registerExactRoutes(registrar);
        paramCtrlElement.registerExactRoutes(registrar);
        deformerTool.registerExactRoutes(registrar);
        brushAndExtension.registerExactRoutes(registrar);
        return Map.copyOf(routes);
    }

    private static boolean hasAllAliases(final VerifiedMemberResolver resolver, final Set<String> requiredAliases) {
        for (final String alias : requiredAliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    static boolean authorized(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        try {
            return resolver.authorizesFeature(
                    EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                    EditorHistorySemanticSelectorContract.CAPABILITY_ID,
                    aliases);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
