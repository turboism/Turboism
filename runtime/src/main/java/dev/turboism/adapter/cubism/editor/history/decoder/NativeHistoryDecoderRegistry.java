package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.SimpleUndoWriterTargetResolver;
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
        void register(
                String classAlias,
                Set<String> requiredAliases,
                NativeHistoryDecoder handler,
                WriterFootprint writerFootprint);

        default void register(
                final String classAlias, final Set<String> requiredAliases, final NativeHistoryDecoder handler) {
            register(classAlias, requiredAliases, handler, WriterFootprint.unknown());
        }
    }

    record ExactRoute(
            String classAlias,
            Set<String> requiredAliases,
            NativeHistoryDecoder handler,
            WriterFootprint writerFootprint) {}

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
        registerAllExactRoutes((classAlias, requiredAliases, handler, writerFootprint) -> {
            final WriterFootprint footprint = Objects.requireNonNull(writerFootprint, "writerFootprint");
            if (!hasAllAliases(resolver, requiredAliases) || !resolver.hasAlias(classAlias)) {
                return;
            }
            final StaticSelector selector = resolver.verifiedSelector(classAlias);
            if (selector.kind() != StaticSelector.Kind.CLASS) {
                return;
            }
            final String className = selector.ownerInternalName().replace('/', '.');
            final ExactRoute existing =
                    routes.putIfAbsent(className, new ExactRoute(classAlias, requiredAliases, handler, footprint));
            if (existing != null) {
                throw new IllegalStateException("Duplicate exact native history decoder route for "
                        + className
                        + ": "
                        + existing.classAlias()
                        + " vs "
                        + classAlias);
            }
        });
        return Map.copyOf(routes);
    }

    void registerAllExactRoutes(final ExactRouteRegistrar registrar) {
        registrar.register(
                "cubism.editor-history.semantic.group.class",
                EditorHistorySemanticSelectorContract.GROUP_REQUIRED_ALIASES,
                group,
                WriterFootprint.group());
        selection.registerExactRoutes(registrar);
        keyFormGrid.registerExactRoutes(registrar);
        partMembership.registerExactRoutes(registrar);
        addOrRemove.registerExactRoutes(registrar);
        registrar.register(
                "cubism.editor-history.semantic.property.class",
                EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES,
                property,
                WriterFootprint.writer((resolver, handles, entry, collector) -> {
                    final Object target = handles.propertyObject().invoke(entry);
                    if (target == null) {
                        collector.abortScan();
                        return;
                    }
                    collector.recordTarget(target, WriterFootprint.TargetScope.DEFAULT);
                }));
        registrar.register(
                "cubism.editor-history.semantic.simple.class",
                EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES,
                simple,
                WriterFootprint.writer((resolver, handles, entry, collector) -> {
                    final Object target = handles.simpleTarget().invoke(entry);
                    if (target == null) {
                        collector.abortScan();
                        return;
                    }
                    final SimpleUndoWriterTargetResolver.TargetResolution resolution =
                            SimpleUndoWriterTargetResolver.resolveWriterTargets(
                                    resolver,
                                    NativeHistoryDecodeContext.writerTargetLookup(resolver, handles),
                                    target);
                    if (!resolution.resolved() || resolution.targets().isEmpty()) {
                        collector.abortScan();
                        return;
                    }
                    for (final Object resolvedTarget : resolution.targets()) {
                        collector.recordTarget(resolvedTarget, WriterFootprint.TargetScope.DEFAULT);
                    }
                }));
        registrar.register(
                "cubism.editor-history.semantic.list.class",
                EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES,
                list,
                WriterFootprint.writer((resolver, handles, entry, collector) -> {
                    final Object targetList = handles.listTarget().invoke(entry);
                    if (!(targetList instanceof java.util.List<?> targets)
                            || targets.size() > NativeHistoryDecodeContext.MAX_NODES) {
                        collector.abortScan();
                        return;
                    }
                    collector.recordCompanionListCandidate(targetList);
                    collector.recordTarget(targetList, WriterFootprint.TargetScope.DEFAULT);
                    for (final Object element : targets) {
                        if (element != null) {
                            collector.recordTarget(element, WriterFootprint.TargetScope.DEFAULT);
                        }
                    }
                }));
        morphTarget.registerExactRoutes(registrar);
        formAnimation.registerExactRoutes(registrar);
        atlasUpdate.registerExactRoutes(registrar);
        paramCtrlElement.registerExactRoutes(registrar);
        deformerTool.registerExactRoutes(registrar);
        brushAndExtension.registerExactRoutes(registrar);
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

    /**
     * Declarative writer-footprint contract registered alongside exact native history decoder
     * routes.
     *
     * <p>{@link GroupUndoDecoder} consumes these declarations during its bounded pre-decode writer
     * scan so live post-state withholding stays aligned with {@link NativeHistoryDecoderRegistry}
     * without duplicating class-dispatch branches.</p>
     */
    static final class WriterFootprint {

        /** Classification of how an exact-route entry participates in {@code GroupUndo} writer scans. */
        enum Kind {
            /** Composite group entry whose children must be recursively scanned in order. */
            GROUP,
            /** Entry that mutates one or more scoped live host targets and may read live post-state. */
            WRITER,
            /** Recognized leaf entry that does not read live post-state or interfere with sibling writers. */
            KNOWN_LEAF,
            /** Conservative fallback treated as an opaque leaf barrier for earlier writers. */
            UNKNOWN
        }

        /**
         * Orthogonal state domain on a host object reference used to isolate unrelated live-target
         * writers in {@link GroupUndoDecoder}.
         */
        enum TargetScope {
            /** Whole-object or default state domain; conflicts with {@code DEFAULT} and {@code KEYFORM_GRID}. */
            DEFAULT(true),
            /** Keyform grid state on an {@code ACParameterControllableSource}; conflicts with {@code DEFAULT}. */
            KEYFORM_GRID(true),
            /** {@code CDeformerOriginalShapeExtension.originalShape} state on a deformer source. */
            ORIGINAL_SHAPE(false),
            /** Auto-face deformer slider controller state. */
            AUTO_FACE_SLIDER(false);

            private final boolean conflictsWithDefaultScope;

            TargetScope(final boolean conflictsWithDefaultScope) {
                this.conflictsWithDefaultScope = conflictsWithDefaultScope;
            }

            boolean conflictsWithDefaultScope() {
                return conflictsWithDefaultScope;
            }
        }

        /** Callback sink used by a {@link TargetExtractor} to report targets during a bounded scan. */
        interface TargetCollector {

            /** Records a scoped write target for the current entry. */
            void recordTarget(Object target, TargetScope scope);

            /**
             * Records a {@code KeyFormGridUndo} keyforms list so an immediately adjacent companion
             * {@code ListUndo} targeting the same list does not withhold this entry's live read.
             */
            void recordKeyformGridKeyformsList(Object keyformsList);

            /**
             * Records a {@code ListUndo} target list as a potential companion to an immediately
             * preceding {@code KeyFormGridUndo}.
             */
            void recordCompanionListCandidate(Object targetList);

            /**
             * Withholds live post-state reads for only the current entry without aborting the group
             * scan or advancing the unknown-leaf barrier.
             */
            void withholdSelf();

            /**
             * Marks the bounded scan incomplete so all discovered writers in the group
             * conservatively withhold live post-state reads.
             */
            void abortScan();
        }

        /** Read-only, passive target extractor invoked during {@code GroupUndo} writer scanning. */
        @FunctionalInterface
        interface TargetExtractor {
            void collect(
                    VerifiedMemberResolver resolver,
                    HistoryDecoderCallSites handles,
                    Object entry,
                    TargetCollector collector);
        }

        private static final WriterFootprint GROUP = new WriterFootprint(Kind.GROUP, null);
        private static final WriterFootprint KNOWN_LEAF = new WriterFootprint(Kind.KNOWN_LEAF, null);
        private static final WriterFootprint UNKNOWN = new WriterFootprint(Kind.UNKNOWN, null);

        private final Kind kind;
        private final TargetExtractor extractor;

        private WriterFootprint(final Kind kind, final TargetExtractor extractor) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.extractor = extractor;
        }

        static WriterFootprint group() {
            return GROUP;
        }

        static WriterFootprint writer(final TargetExtractor extractor) {
            return new WriterFootprint(Kind.WRITER, Objects.requireNonNull(extractor, "extractor"));
        }

        static WriterFootprint knownLeaf() {
            return KNOWN_LEAF;
        }

        static WriterFootprint unknown() {
            return UNKNOWN;
        }

        Kind kind() {
            return kind;
        }

        TargetExtractor extractor() {
            return extractor;
        }
    }
}
