package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_SUMMARY_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.sanitize;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.swing.SwingUndoWriteFootprintScanner;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import javax.swing.undo.UndoableEdit;

/**
 * Tiered, read-only decoder registry for Swing {@link UndoableEdit} instances across Cubism
 * sub-editors.
 *
 * <p>Decoding runs in two tiers:</p>
 * <ul>
 *   <li><b>Tier-2</b>: structured semantic decoders for Physics, Template transforms, Scene
 *       Blending, Texture Atlas editor, and Movie timeline tracks, plus bounded recursive traversal
 *       of Swing compound edits into {@link HistoryGroup}.</li>
 *   <li><b>Tier-1</b>: universal baseline projection for all 82 concrete Swing
 *       {@code UndoableEdit} classes using {@link UndoableEdit#getPresentationName()},
 *       {@link UndoableEdit#isSignificant()}, and JSON-backed domain classification via
 *       {@link SwingUndoDomainClassifier}.</li>
 * </ul>
 */
public final class SwingUndoDecoderRegistry implements AutoCloseable {

    static final int MAX_DEPTH = 4;
    static final int MAX_CHILDREN = 64;
    static final int MAX_NODES = 128;
    private static final String DEFAULT_PRESENTATION_NAME = "History entry";
    private static final String POST_STATE_UNAVAILABLE_CODE = "history.detail.post-state-unavailable";
    private static final Object LAZY_PRIMITIVE_LOCK = new Object();
    private static final ReferenceQueue<Object> COLLECTED_LAZY_PRIMITIVE_EDITS = new ReferenceQueue<>();
    private static final Set<IdentityWeakKey> LAZY_PRIMITIVE_AFTER_POPULATED = new HashSet<>();

    /**
     * Execution context governing whether Tier-2 Swing undo decoders may invoke authorized
     * read-only getters on live host targets to reconstruct lazily populated post-state fields.
     */
    public enum SwingUndoDecodeContext {
        /**
         * Decoding an edit as it is pushed onto the tip of a Swing {@code UndoManager} via
         * {@code addEdit}. The live host target reflects this edit's post-state, so authorized
         * read-only live-target getters may be used when the edit's own {@code after} field has not
         * yet been populated by {@code undo()}.
         */
        ADD_EDIT_TIP(true),

        /**
         * Decoding an edit during snapshot projection or historical stack inspection. Live host
         * targets may have diverged from this edit's post-state, so live-target reads are
         * forbidden.
         */
        SNAPSHOT_PROJECTION(false);

        private final boolean allowLiveTargetPostState;

        SwingUndoDecodeContext(final boolean allowLiveTargetPostState) {
            this.allowLiveTargetPostState = allowLiveTargetPostState;
        }

        /**
         * Returns whether Tier-2 decoders may read live host targets to reconstruct lazily
         * populated post-state fields.
         *
         * @return {@code true} only for {@link #ADD_EDIT_TIP}
         */
        public boolean allowLiveTargetPostState() {
            return allowLiveTargetPostState;
        }
    }

    /**
     * Projected result for one Swing {@link UndoableEdit}.
     *
     * @param label presentation label for the edit
     * @param significant whether the edit is marked significant
     * @param domain normalized domain token
     * @param detail structured history entry detail
     * @param tier2 whether a Tier-2 semantic decoder handled the edit
     * @param lazyPostStatePending whether the edit has lazily populated post-state that could not
     *     yet be resolved and should be refreshed after {@code undo()}
     */
    public record SwingDecodeResult(
            String label,
            boolean significant,
            String domain,
            HistoryEntryDetail detail,
            boolean tier2,
            boolean lazyPostStatePending) {
        /**
         * Validates non-null components of a decoded Swing undo result.
         *
         * @param label presentation label for the edit
         * @param significant whether the edit is marked significant
         * @param domain normalized domain token
         * @param detail structured history entry detail
         * @param tier2 whether a Tier-2 semantic decoder handled the edit
         * @param lazyPostStatePending whether lazy post-state is still pending {@code undo()}
         */
        public SwingDecodeResult {
            label = Objects.requireNonNull(label, "label");
            domain = Objects.requireNonNull(domain, "domain");
            detail = Objects.requireNonNull(detail, "detail");
        }

        /**
         * Creates a decoded Swing undo result with {@code lazyPostStatePending = false}.
         *
         * @param label presentation label for the edit
         * @param significant whether the edit is marked significant
         * @param domain normalized domain token
         * @param detail structured history entry detail
         * @param tier2 whether a Tier-2 semantic decoder handled the edit
         */
        public SwingDecodeResult(
                final String label,
                final boolean significant,
                final String domain,
                final HistoryEntryDetail detail,
                final boolean tier2) {
            this(label, significant, domain, detail, tier2, false);
        }
    }

    record Tier2Decode(HistoryEntryDetail detail, boolean lazyPostStatePending) {
        Tier2Decode {
            detail = Objects.requireNonNull(detail, "detail");
        }

        static Tier2Decode of(final HistoryEntryDetail detail) {
            return new Tier2Decode(detail, false);
        }

        static Tier2Decode pendingLazy(final HistoryEntryDetail detail) {
            return new Tier2Decode(detail, true);
        }
    }

    @FunctionalInterface
    interface Tier2Handler {
        Optional<HistoryEntryDetail> decode(VerifiedMemberResolver resolver, Object edit, String label);
    }

    @FunctionalInterface
    interface ContextualTier2Handler {
        Optional<Tier2Decode> decode(
                VerifiedMemberResolver resolver, Object edit, String label, SwingUndoDecodeContext context);
    }

    @FunctionalInterface
    interface LiveTargetExtractor {
        void extract(VerifiedMemberResolver resolver, Object edit, LiveTargetCollector collector);
    }

    interface LiveTargetCollector extends SwingUndoWriteFootprintScanner.TargetCollector {}

    interface Tier2RouteRegistrar {
        void register(String classAlias, Set<String> requiredAliases, Tier2Handler handler);

        default void registerContextual(
                final String classAlias, final Set<String> requiredAliases, final ContextualTier2Handler handler) {
            registerContextual(classAlias, requiredAliases, handler, null);
        }

        void registerContextual(
                String classAlias,
                Set<String> requiredAliases,
                ContextualTier2Handler handler,
                LiveTargetExtractor targetExtractor);
    }

    private record Tier2Route(
            Set<String> requiredAliases,
            ContextualTier2Handler handler,
            boolean contextual,
            LiveTargetExtractor targetExtractor) {}

    private record Tier2Binding(Map<String, Tier2Route> routes, HistoryDecoderRuntime handles) {}

    private final SwingPhysicsUndoDecoder physics = new SwingPhysicsUndoDecoder();
    private final SwingTemplateUndoDecoder template = new SwingTemplateUndoDecoder();
    private final SwingSceneBlendingUndoDecoder sceneBlending = new SwingSceneBlendingUndoDecoder();
    private final SwingAtlasEditorUndoDecoder atlas = new SwingAtlasEditorUndoDecoder();
    private final SwingMovieTrackUndoDecoder movie = new SwingMovieTrackUndoDecoder();
    private final SwingMovieEditorUndoDecoder movieEditor = new SwingMovieEditorUndoDecoder();
    private final SwingMorphEditorUndoDecoder morphEditor = new SwingMorphEditorUndoDecoder();
    private final SwingDesignLayerUndoDecoder designLayer = new SwingDesignLayerUndoDecoder();
    private final SwingAnimeUndoDecoder anime = new SwingAnimeUndoDecoder();
    private final SwingUiCoreUndoDecoder uiCore = new SwingUiCoreUndoDecoder();
    private final SwingLegacyUiUndoDecoder legacyUi = new SwingLegacyUiUndoDecoder();
    private final NativeHistoryDecoderRegistry nativeDecoders;
    private final Supplier<Optional<VerifiedMemberResolver>> nativeResolver;
    private final Map<VerifiedMemberResolver, Tier2Binding> tier2DispatchCache = new WeakHashMap<>();

    /** Creates a Swing decoder registry without native bridge delegation. */
    public SwingUndoDecoderRegistry() {
        this(null, Optional::empty);
    }

    /**
     * Creates a Swing decoder registry that can unwrap verified native-to-Swing bridge wrappers
     * into {@link NativeHistoryDecoderRegistry}.
     *
     * @param nativeDecoders optional native history decoder registry for bridge unwrapping
     * @param nativeResolver supplier of the optional native editor-model {@link VerifiedMemberResolver}
     */
    public SwingUndoDecoderRegistry(
            final NativeHistoryDecoderRegistry nativeDecoders,
            final Supplier<Optional<VerifiedMemberResolver>> nativeResolver) {
        this.nativeDecoders = nativeDecoders;
        this.nativeResolver = Objects.requireNonNull(nativeResolver, "nativeResolver");
    }

    static Set<String> declaredTier2TargetTypes() {
        final java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>();
        types.addAll(SwingPhysicsUndoDecoder.declaredTargetTypes());
        types.addAll(SwingTemplateUndoDecoder.declaredTargetTypes());
        types.addAll(SwingSceneBlendingUndoDecoder.declaredTargetTypes());
        types.addAll(SwingAtlasEditorUndoDecoder.declaredTargetTypes());
        types.addAll(SwingMovieTrackUndoDecoder.declaredTargetTypes());
        types.addAll(SwingMovieEditorUndoDecoder.declaredTargetTypes());
        types.addAll(SwingMorphEditorUndoDecoder.declaredTargetTypes());
        types.addAll(SwingDesignLayerUndoDecoder.declaredTargetTypes());
        types.addAll(SwingAnimeUndoDecoder.declaredTargetTypes());
        types.addAll(SwingUiCoreUndoDecoder.declaredTargetTypes());
        types.addAll(SwingLegacyUiUndoDecoder.declaredTargetTypes());
        return Set.copyOf(types);
    }

    static Set<String> declaredTier2Properties() {
        final java.util.LinkedHashSet<String> properties = new java.util.LinkedHashSet<>();
        properties.addAll(SwingPhysicsUndoDecoder.declaredProperties());
        properties.addAll(SwingTemplateUndoDecoder.declaredProperties());
        properties.addAll(SwingSceneBlendingUndoDecoder.declaredProperties());
        properties.addAll(SwingAtlasEditorUndoDecoder.declaredProperties());
        properties.addAll(SwingMovieTrackUndoDecoder.declaredProperties());
        properties.addAll(SwingMovieEditorUndoDecoder.declaredProperties());
        properties.addAll(SwingMorphEditorUndoDecoder.declaredProperties());
        properties.addAll(SwingDesignLayerUndoDecoder.declaredProperties());
        properties.addAll(SwingAnimeUndoDecoder.declaredProperties());
        properties.addAll(SwingUiCoreUndoDecoder.declaredProperties());
        properties.addAll(SwingLegacyUiUndoDecoder.declaredProperties());
        return Set.copyOf(properties);
    }

    static Set<String> declaredDiagnosticCodes() {
        final java.util.LinkedHashSet<String> codes = new java.util.LinkedHashSet<>();
        codes.add("history.swing.tier1-projected");
        codes.add("history.swing.compound-partial");
        codes.add("history.swing.depth-or-node-limit");
        codes.add("history.swing.decoder-failed");
        codes.addAll(SwingPhysicsUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingTemplateUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingSceneBlendingUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingAtlasEditorUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingMovieTrackUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingMovieEditorUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingMorphEditorUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingDesignLayerUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingAnimeUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingUiCoreUndoDecoder.declaredDiagnosticCodes());
        codes.addAll(SwingLegacyUiUndoDecoder.declaredDiagnosticCodes());
        return Set.copyOf(codes);
    }

    /**
     * Decodes one Swing {@link UndoableEdit} using Tier-2 decoders when matched and Tier-1
     * universal projection otherwise, defaulting to {@link SwingUndoDecodeContext#SNAPSHOT_PROJECTION}.
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @param edit host Swing {@code UndoableEdit} instance
     * @return projected label, significance, domain, and {@link HistoryEntryDetail}
     */
    public SwingDecodeResult decode(final VerifiedMemberResolver resolver, final Object edit) {
        return decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
    }

    /**
     * Decodes one Swing {@link UndoableEdit} in the specified {@link SwingUndoDecodeContext}.
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @param edit host Swing {@code UndoableEdit} instance
     * @param context decode context governing live-target post-state reads
     * @return projected label, significance, domain, and {@link HistoryEntryDetail}
     */
    public SwingDecodeResult decode(
            final VerifiedMemberResolver resolver, final Object edit, final SwingUndoDecodeContext context) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(edit, "edit");
        final SwingUndoDecodeContext decodeContext = Objects.requireNonNull(context, "context");
        final Tier2Binding binding = tier2Binding(resolver);
        final DecodeBudget budget = new DecodeBudget();
        return HistoryDecoderRuntime.runWithScope(
                resolver, binding.handles(), ignored -> decodeInternal(resolver, edit, decodeContext, budget, 0));
    }

    @Override
    public void close() {
        final List<HistoryDecoderRuntime> toClose;
        synchronized (tier2DispatchCache) {
            toClose = new ArrayList<>(tier2DispatchCache.size());
            for (final Tier2Binding binding : tier2DispatchCache.values()) {
                if (binding != null && binding.handles() != null) {
                    toClose.add(binding.handles());
                }
            }
            tier2DispatchCache.clear();
        }
        for (final HistoryDecoderRuntime handles : toClose) {
            handles.close();
        }
    }

    private SwingDecodeResult decodeInternal(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final SwingUndoDecodeContext context,
            final DecodeBudget budget,
            final int depth) {
        final boolean significant = isSignificant(edit);
        final String domain = SwingUndoDomainClassifier.classify(resolver, edit);
        final String label = normalizedSummary(domain);

        if (!budget.enter(edit, depth)) {
            return new SwingDecodeResult(
                    label,
                    significant,
                    domain,
                    HistoryEntryDetail.labelOnly(
                            label, HistoryOrigin.hostUnattributed(), "history.swing.depth-or-node-limit"),
                    false);
        }

        try {
            if (isExactInstance(resolver, EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS, edit)) {
                final Optional<CompoundProjection> compound =
                        decodeCompound(resolver, edit, domain, label, context, budget, depth);
                if (compound.isPresent()) {
                    final CompoundProjection projected = compound.orElseThrow();
                    return new SwingDecodeResult(
                            normalizedSummary(projected.domain()),
                            significant,
                            projected.domain(),
                            projected.detail(),
                            true,
                            projected.lazyPostStatePending());
                }
            }

            if (isExactInstance(resolver, EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, edit)) {
                final Optional<CompoundProjection> nestedManager =
                        decodeNestedManager(resolver, edit, label, context, budget, depth);
                if (nestedManager.isPresent()) {
                    final CompoundProjection projected = nestedManager.orElseThrow();
                    return new SwingDecodeResult(
                            label, significant, domain, projected.detail(), true, projected.lazyPostStatePending());
                }
            }

            if (isExactInstance(resolver, EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS, edit)) {
                final Optional<HistoryEntryDetail> bridged =
                        decodeNativeBridge(resolver, edit, label, label, context, budget, depth);
                if (bridged.isPresent()) {
                    final HistoryEntryDetail detail = bridged.orElseThrow();
                    final boolean limited = detail.degradationCode()
                            .filter("history.swing.depth-or-node-limit"::equals)
                            .isPresent();
                    final boolean lazyPostStatePending = !limited && containsPendingPostState(detail, 0);
                    return new SwingDecodeResult(label, significant, domain, detail, !limited, lazyPostStatePending);
                }
            }

            final Optional<List<?>> tableBatchEdits = uiCore.readTableBatchEdits(resolver, edit);
            if (tableBatchEdits.isPresent()) {
                final Optional<CompoundProjection> projected = projectChildGroup(
                        resolver,
                        edit,
                        tableBatchEdits.orElseThrow(),
                        domain,
                        label,
                        context,
                        budget,
                        depth,
                        false,
                        false);
                if (projected.isPresent()) {
                    final CompoundProjection group = projected.orElseThrow();
                    return new SwingDecodeResult(
                            label, significant, domain, group.detail(), true, group.lazyPostStatePending());
                }
            }

            final Optional<Object> legacyDelegate = legacyUi.readDelegate(resolver, edit);
            if (legacyDelegate.isPresent()) {
                return decodeInternal(resolver, legacyDelegate.orElseThrow(), context, budget, depth + 1);
            }

            final SwingUndoDecodeContext effectiveContext = budget.effectiveContext(edit, context);
            final Optional<Tier2Decode> tier2 = decodeTier2(resolver, edit, label, effectiveContext);
            if (tier2.isPresent()) {
                final Tier2Decode decoded = tier2.orElseThrow();
                return new SwingDecodeResult(
                        label, significant, domain, decoded.detail(), true, decoded.lazyPostStatePending());
            }

            return new SwingDecodeResult(label, significant, domain, tier1Detail(label, domain), false);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return new SwingDecodeResult(
                    label,
                    significant,
                    domain,
                    HistoryEntryDetail.labelOnly(
                            label, HistoryOrigin.hostUnattributed(), "history.swing.decoder-failed"),
                    false);
        }
    }

    private Optional<Tier2Decode> decodeTier2(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Tier2Route route = tier2RouteFor(resolver, edit);
        if (route == null) {
            return Optional.empty();
        }
        return route.handler().decode(resolver, edit, label, context);
    }

    private Tier2Route tier2RouteFor(final VerifiedMemberResolver resolver, final Object edit) {
        final Class<?> editClass = edit.getClass();
        if (editClass.getClassLoader() != resolver.hostClassLoader()) {
            return null;
        }
        final Tier2Route route = tier2DispatchTable(resolver).get(editClass.getName());
        if (route == null || !SwingUndoDecoderSupport.authorized(resolver, route.requiredAliases())) {
            return null;
        }
        return route;
    }

    private Map<String, Tier2Route> tier2DispatchTable(final VerifiedMemberResolver resolver) {
        return tier2Binding(resolver).routes();
    }

    private Tier2Binding tier2Binding(final VerifiedMemberResolver resolver) {
        synchronized (tier2DispatchCache) {
            final Tier2Binding cached = tier2DispatchCache.get(resolver);
            if (cached != null && !cached.handles().isClosed()) {
                return cached;
            }
        }
        final Map<String, Tier2Route> builtRoutes = buildTier2DispatchTable(resolver);
        final HistoryDecoderRuntime builtHandles = HistoryDecoderRuntime.open(resolver);
        final Tier2Binding built = new Tier2Binding(builtRoutes, builtHandles);
        synchronized (tier2DispatchCache) {
            final Tier2Binding existing = tier2DispatchCache.get(resolver);
            if (existing != null && !existing.handles().isClosed()) {
                builtHandles.close();
                return existing;
            }
            tier2DispatchCache.put(resolver, built);
            return built;
        }
    }

    private Map<String, Tier2Route> buildTier2DispatchTable(final VerifiedMemberResolver resolver) {
        final Map<String, Tier2Route> routes = new HashMap<>();
        final Tier2RouteRegistrar registrar = new Tier2RouteRegistrar() {
            @Override
            public void register(
                    final String classAlias, final Set<String> requiredAliases, final Tier2Handler handler) {
                registerRoute(
                        classAlias,
                        requiredAliases,
                        (res, edit, label, context) ->
                                handler.decode(res, edit, label).map(Tier2Decode::of),
                        false,
                        null);
            }

            @Override
            public void registerContextual(
                    final String classAlias,
                    final Set<String> requiredAliases,
                    final ContextualTier2Handler handler,
                    final LiveTargetExtractor targetExtractor) {
                registerRoute(classAlias, requiredAliases, handler, true, targetExtractor);
            }

            private void registerRoute(
                    final String classAlias,
                    final Set<String> requiredAliases,
                    final ContextualTier2Handler handler,
                    final boolean contextual,
                    final LiveTargetExtractor targetExtractor) {
                if (!hasAllAliases(resolver, requiredAliases) || !resolver.hasAlias(classAlias)) {
                    return;
                }
                final StaticSelector selector = resolver.verifiedSelector(classAlias);
                if (selector.kind() != StaticSelector.Kind.CLASS) {
                    return;
                }
                routes.putIfAbsent(
                        selector.ownerInternalName().replace('/', '.'),
                        new Tier2Route(requiredAliases, handler, contextual, targetExtractor));
            }
        };

        physics.registerExactRoutes(registrar);
        template.registerExactRoutes(registrar);
        sceneBlending.registerExactRoutes(registrar);
        atlas.registerExactRoutes(registrar);
        movie.registerExactRoutes(registrar);
        movieEditor.registerExactRoutes(registrar);
        morphEditor.registerExactRoutes(registrar);
        designLayer.registerExactRoutes(registrar);
        anime.registerExactRoutes(registrar);
        uiCore.registerExactRoutes(registrar);
        legacyUi.registerExactRoutes(resolver, registrar);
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

    static String normalizedSummary(final String domain) {
        if (domain != null && !domain.isBlank() && !SwingUndoDomainClassifier.UNKNOWN_DOMAIN.equals(domain)) {
            return domain;
        }
        return SwingUndoDomainClassifier.UNKNOWN_DOMAIN;
    }

    private record CompoundProjection(HistoryEntryDetail detail, String domain, boolean lazyPostStatePending) {}

    private Optional<CompoundProjection> decodeCompound(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String domain,
            final String label,
            final SwingUndoDecodeContext context,
            final DecodeBudget budget,
            final int depth) {
        final Optional<Object> rawList =
                readField(resolver, EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS, edit);
        if (rawList.isEmpty() || !(rawList.orElseThrow() instanceof List<?> childEdits)) {
            return Optional.empty();
        }
        return projectChildGroup(resolver, edit, childEdits, domain, label, context, budget, depth, false, true);
    }

    private Optional<CompoundProjection> decodeNestedManager(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context,
            final DecodeBudget budget,
            final int depth) {
        if (!authorized(
                resolver,
                Set.of(
                        EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS))) {
            return Optional.empty();
        }
        final Optional<Object> rawList = invoke(resolver, EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, edit);
        if (rawList.isEmpty() || !(rawList.orElseThrow() instanceof List<?> childEdits)) {
            return Optional.empty();
        }
        return projectChildGroup(
                resolver,
                edit,
                childEdits,
                SwingUndoDomainClassifier.UNKNOWN_DOMAIN,
                label,
                context,
                budget,
                depth,
                true,
                false);
    }

    private Optional<HistoryEntryDetail> decodeNativeBridge(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String bridgeLabel,
            final String fallbackLabel,
            final SwingUndoDecodeContext context,
            final DecodeBudget budget,
            final int depth) {
        if (!authorized(
                resolver,
                Set.of(
                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS))) {
            return Optional.empty();
        }
        final Optional<Object> rawWrapped =
                readField(resolver, EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS, edit);
        if (rawWrapped.isEmpty()) {
            return Optional.empty();
        }
        final Object wrapped = rawWrapped.orElseThrow();
        if (!budget.enter(wrapped, depth + 1)) {
            return Optional.of(HistoryEntryDetail.labelOnly(
                    fallbackLabel, HistoryOrigin.hostUnattributed(), "history.swing.depth-or-node-limit"));
        }
        if (nativeDecoders == null) {
            return Optional.empty();
        }
        final Optional<VerifiedMemberResolver> activeNativeResolver;
        try {
            activeNativeResolver = Objects.requireNonNull(nativeResolver.get(), "nativeResolver.get()");
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
        if (activeNativeResolver.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDecodeResult decoded = nativeDecoders.decode(
                activeNativeResolver.orElseThrow(), wrapped, bridgeLabel, context.allowLiveTargetPostState());
        return decoded.detail();
    }

    private static boolean containsPendingPostState(final HistoryEntryDetail detail, final int depth) {
        if (detail == null || depth > MAX_DEPTH) {
            return false;
        }
        if (detail.degradationCode().filter(POST_STATE_UNAVAILABLE_CODE::equals).isPresent()) {
            return true;
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isEmpty()) {
            return false;
        }
        for (final HistoryEntryDetail child : group.orElseThrow().children()) {
            if (containsPendingPostState(child, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private Optional<CompoundProjection> projectChildGroup(
            final VerifiedMemberResolver resolver,
            final Object parentEdit,
            final List<?> childEdits,
            final String parentDomain,
            final String label,
            final SwingUndoDecodeContext context,
            final DecodeBudget budget,
            final int depth,
            final boolean allowEmptyGroup,
            final boolean allowSingleChildHoist) {
        final int total = childEdits.size();
        if (total == 0) {
            if (!allowEmptyGroup) {
                return Optional.empty();
            }
            final HistoryGroup emptyGroup = new HistoryGroup(Optional.empty(), 0, List.of(), false);
            return Optional.of(new CompoundProjection(
                    new HistoryEntryDetail(
                            summary(label),
                            HistoryAction.DetailLevel.PARTIAL,
                            HistoryOrigin.hostUnattributed(),
                            List.of(),
                            List.of(),
                            Optional.of(emptyGroup),
                            Optional.of("history.swing.compound-partial")),
                    parentDomain,
                    false));
        }
        if (context == SwingUndoDecodeContext.ADD_EDIT_TIP && !budget.isWriteScanCompleted()) {
            withholdEarlierWriters(resolver, parentEdit, childEdits, budget, depth);
        }
        final int limit = Math.min(total, MAX_CHILDREN);
        final List<HistoryEntryDetail> projected = new ArrayList<>(limit);
        SwingDecodeResult singleChildResult = null;
        boolean truncated = total > limit;
        boolean allFull = true;
        boolean anyLazyPending = false;
        for (int index = 0; index < limit; index++) {
            final Object child = childEdits.get(index);
            if (child == null) {
                truncated = true;
                allFull = false;
                continue;
            }
            final SwingUndoDecodeContext childContext = budget.effectiveContext(child, context);
            final SwingDecodeResult childResult = decodeInternal(resolver, child, childContext, budget, depth + 1);
            if (total == 1) {
                singleChildResult = childResult;
            }
            if (childResult.lazyPostStatePending()) {
                anyLazyPending = true;
            }
            final HistoryEntryDetail childDetail = childResult.detail();
            if (childDetail.detailLevel() != HistoryAction.DetailLevel.FULL) {
                allFull = false;
            }
            if (childDetail.group().map(HistoryGroup::truncated).orElse(false)
                    || childDetail
                            .degradationCode()
                            .filter("history.swing.depth-or-node-limit"::equals)
                            .isPresent()) {
                truncated = true;
            }
            projected.add(childDetail);
        }
        final HistoryGroup group = new HistoryGroup(Optional.empty(), total, projected, truncated);
        if (allowSingleChildHoist && total == 1 && !truncated && projected.size() == 1 && singleChildResult != null) {
            final HistoryEntryDetail childDetail = singleChildResult.detail();
            if (childDetail.detailLevel() != HistoryAction.DetailLevel.LABEL_ONLY
                    && !childDetail.targets().isEmpty()
                    && !childDetail.changes().isEmpty()) {
                final String hoistedDomain =
                        !SwingUndoDomainClassifier.UNKNOWN_DOMAIN.equals(singleChildResult.domain())
                                ? singleChildResult.domain()
                                : parentDomain;
                final String hoistedLabel = normalizedSummary(hoistedDomain);
                return Optional.of(new CompoundProjection(
                        new HistoryEntryDetail(
                                summary(hoistedLabel),
                                childDetail.detailLevel(),
                                childDetail.origin(),
                                childDetail.targets(),
                                childDetail.changes(),
                                Optional.of(group),
                                childDetail.degradationCode()),
                        hoistedDomain,
                        singleChildResult.lazyPostStatePending()));
            }
        }
        if (allFull && !truncated && !projected.isEmpty()) {
            return Optional.of(new CompoundProjection(
                    new HistoryEntryDetail(
                            summary(label),
                            HistoryAction.DetailLevel.FULL,
                            HistoryOrigin.hostUnattributed(),
                            List.of(),
                            List.of(),
                            Optional.of(group),
                            Optional.empty()),
                    parentDomain,
                    anyLazyPending));
        }
        return Optional.of(new CompoundProjection(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(group),
                        Optional.of("history.swing.compound-partial")),
                parentDomain,
                anyLazyPending));
    }

    private static HistoryEntryDetail tier1Detail(final String label, final String domain) {
        final HistoryTarget domainTarget = new HistoryTarget(domain, Optional.empty(), Optional.empty());
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(domainTarget),
                List.of(),
                Optional.empty(),
                Optional.of("history.swing.tier1-projected"));
    }

    static String presentationName(final Object edit) {
        if (edit instanceof UndoableEdit swingEdit) {
            try {
                final String name = sanitize(swingEdit.getPresentationName(), MAX_SUMMARY_LENGTH);
                if (!name.isEmpty()) {
                    return name;
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return DEFAULT_PRESENTATION_NAME;
    }

    static boolean isSignificant(final Object edit) {
        if (edit instanceof UndoableEdit swingEdit) {
            try {
                return swingEdit.isSignificant();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return true;
    }

    /**
     * Weakly records that {@code edit} has completed {@code undo()} and populated its lazy
     * primitive after-state fields, without strongly retaining {@code edit}.
     *
     * @param edit host {@code UndoableEdit} instance whose lazy primitive after-state is populated
     */
    public static void markLazyPrimitiveAfterPopulated(final Object edit) {
        if (edit == null) {
            return;
        }
        synchronized (LAZY_PRIMITIVE_LOCK) {
            pruneCollectedLazyPrimitiveEditsLocked();
            final IdentityWeakKey lookup = new IdentityWeakKey(edit);
            if (!LAZY_PRIMITIVE_AFTER_POPULATED.contains(lookup)) {
                LAZY_PRIMITIVE_AFTER_POPULATED.add(new IdentityWeakKey(edit, COLLECTED_LAZY_PRIMITIVE_EDITS));
            }
        }
    }

    /**
     * Reports whether {@code edit} was previously recorded as having populated its lazy primitive
     * after-state fields, without retaining a strong reference.
     *
     * @param edit host {@code UndoableEdit} instance to query
     * @return {@code true} if {@code edit} was recorded as populated
     */
    public static boolean wasLazyPrimitiveAfterPopulated(final Object edit) {
        if (edit == null) {
            return false;
        }
        synchronized (LAZY_PRIMITIVE_LOCK) {
            pruneCollectedLazyPrimitiveEditsLocked();
            return LAZY_PRIMITIVE_AFTER_POPULATED.contains(new IdentityWeakKey(edit));
        }
    }

    /** Clears all weakly recorded lazy-primitive after-state markers. */
    public static void clearLazyPrimitiveAfterPopulated() {
        synchronized (LAZY_PRIMITIVE_LOCK) {
            LAZY_PRIMITIVE_AFTER_POPULATED.clear();
            while (COLLECTED_LAZY_PRIMITIVE_EDITS.poll() != null) {
                // Drain stale reference notifications after reset.
            }
        }
    }

    private static void pruneCollectedLazyPrimitiveEditsLocked() {
        for (Object expired; (expired = COLLECTED_LAZY_PRIMITIVE_EDITS.poll()) != null; ) {
            LAZY_PRIMITIVE_AFTER_POPULATED.remove(expired);
        }
    }

    private static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakKey(final Object referent) {
            super(referent);
            this.identityHash = System.identityHashCode(referent);
        }

        private IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object referent = get();
            return referent != null && other instanceof IdentityWeakKey key && referent == key.get();
        }
    }

    private void withholdEarlierWriters(
            final VerifiedMemberResolver resolver,
            final Object parentEdit,
            final List<?> childEdits,
            final DecodeBudget budget,
            final int depth) {
        budget.markWriteScanCompleted();
        final SwingUndoWriteFootprintScanner.ScanResult result = SwingUndoWriteFootprintScanner.scan(
                parentEdit,
                childEdits,
                depth,
                MAX_DEPTH,
                MAX_CHILDREN,
                MAX_NODES,
                budget.copyVisited(),
                budget.nodeCount(),
                (node, collector) -> inspectWriteFootprintNode(resolver, node, collector));
        if (result.withholdAll()) {
            budget.withholdAllLivePostState();
            return;
        }
        for (final Object withheld : result.withheldEdits()) {
            budget.withholdLivePostState(withheld);
        }
    }

    private SwingUndoWriteFootprintScanner.NodeStep inspectWriteFootprintNode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final SwingUndoWriteFootprintScanner.TargetCollector collector) {
        if (isExactInstance(resolver, EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS, edit)) {
            final Optional<Object> rawList =
                    readField(resolver, EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS, edit);
            if (rawList.isPresent() && rawList.orElseThrow() instanceof List<?> childEdits) {
                return new SwingUndoWriteFootprintScanner.NodeStep.Children(childEdits);
            }
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.UNKNOWN;
        }
        if (isExactInstance(resolver, EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, edit)) {
            if (authorized(
                    resolver,
                    Set.of(
                            EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                            EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS))) {
                final Optional<Object> rawList =
                        invoke(resolver, EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, edit);
                if (rawList.isPresent() && rawList.orElseThrow() instanceof List<?> childEdits) {
                    return new SwingUndoWriteFootprintScanner.NodeStep.Children(childEdits);
                }
            }
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.UNKNOWN;
        }
        if (isExactInstance(resolver, EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS, edit)) {
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.UNKNOWN;
        }
        final Optional<List<?>> tableBatchEdits = uiCore.readTableBatchEdits(resolver, edit);
        if (tableBatchEdits.isPresent()) {
            return new SwingUndoWriteFootprintScanner.NodeStep.Children(tableBatchEdits.orElseThrow());
        }
        final Optional<Object> legacyDelegate = legacyUi.readDelegate(resolver, edit);
        if (legacyDelegate.isPresent()) {
            return new SwingUndoWriteFootprintScanner.NodeStep.Delegate(legacyDelegate.orElseThrow());
        }
        final Tier2Route route = tier2RouteFor(resolver, edit);
        if (route == null) {
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.UNKNOWN;
        }
        if (!route.contextual()) {
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.NON_CONTEXTUAL;
        }
        final LiveTargetExtractor extractor = route.targetExtractor();
        if (extractor == null) {
            return SwingUndoWriteFootprintScanner.NodeStep.Leaf.CONTEXTUAL_UNRESOLVABLE;
        }
        extractor.extract(resolver, edit, adaptTargetCollector(collector));
        return SwingUndoWriteFootprintScanner.NodeStep.Leaf.CONTEXTUAL_EXTRACTED;
    }

    private static LiveTargetCollector adaptTargetCollector(
            final SwingUndoWriteFootprintScanner.TargetCollector delegate) {
        return new LiveTargetCollector() {
            @Override
            public void recordIdentity(final Object target) {
                delegate.recordIdentity(target);
            }

            @Override
            public void recordComposite(final Object owner, final Object subKey) {
                delegate.recordComposite(owner, subKey);
            }

            @Override
            public void recordTableCell(final Object table, final int row, final int col) {
                delegate.recordTableCell(table, row, col);
            }

            @Override
            public void recordValue(final String namespace, final Object key) {
                delegate.recordValue(namespace, key);
            }
        };
    }

    private static final class DecodeBudget {
        private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<Object> withheldLivePostState = Collections.newSetFromMap(new IdentityHashMap<>());
        private int nodes;
        private boolean writeScanCompleted;
        private boolean allLivePostStateWithheld;

        boolean enter(final Object node, final int depth) {
            if (depth > MAX_DEPTH || nodes >= MAX_NODES || !visited.add(node)) {
                return false;
            }
            nodes++;
            return true;
        }

        Set<Object> copyVisited() {
            final Set<Object> copy = Collections.newSetFromMap(new IdentityHashMap<>());
            copy.addAll(visited);
            return copy;
        }

        int nodeCount() {
            return nodes;
        }

        boolean isWriteScanCompleted() {
            return writeScanCompleted;
        }

        void markWriteScanCompleted() {
            this.writeScanCompleted = true;
        }

        void withholdAllLivePostState() {
            this.allLivePostStateWithheld = true;
        }

        void withholdLivePostState(final Object edit) {
            if (edit != null) {
                this.withheldLivePostState.add(edit);
            }
        }

        SwingUndoDecodeContext effectiveContext(final Object edit, final SwingUndoDecodeContext requested) {
            if (requested != SwingUndoDecodeContext.ADD_EDIT_TIP) {
                return requested;
            }
            if (allLivePostStateWithheld || withheldLivePostState.contains(edit)) {
                return SwingUndoDecodeContext.SNAPSHOT_PROJECTION;
            }
            return requested;
        }
    }
}
