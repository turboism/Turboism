package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_SUMMARY_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.sanitize;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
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
public final class SwingUndoDecoderRegistry {

    static final int MAX_DEPTH = 4;
    static final int MAX_CHILDREN = 64;
    static final int MAX_NODES = 128;

    /**
     * Projected result for one Swing {@link UndoableEdit}.
     *
     * @param label presentation label for the edit
     * @param significant whether the edit is marked significant
     * @param domain normalized domain token
     * @param detail structured history entry detail
     * @param tier2 whether a Tier-2 semantic decoder handled the edit
     */
    public record SwingDecodeResult(
            String label, boolean significant, String domain, HistoryEntryDetail detail, boolean tier2) {
        /**
         * Validates non-null components of a decoded Swing undo result.
         *
         * @param label presentation label for the edit
         * @param significant whether the edit is marked significant
         * @param domain normalized domain token
         * @param detail structured history entry detail
         * @param tier2 whether a Tier-2 semantic decoder handled the edit
         */
        public SwingDecodeResult {
            label = Objects.requireNonNull(label, "label");
            domain = Objects.requireNonNull(domain, "domain");
            detail = Objects.requireNonNull(detail, "detail");
        }
    }

    @FunctionalInterface
    interface Tier2Handler {
        Optional<HistoryEntryDetail> decode(VerifiedMemberResolver resolver, Object edit, String label);
    }

    @FunctionalInterface
    interface Tier2RouteRegistrar {
        void register(String classAlias, Set<String> requiredAliases, Tier2Handler handler);
    }

    private record Tier2Route(Set<String> requiredAliases, Tier2Handler handler) {}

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
    private final Map<VerifiedMemberResolver, Map<String, Tier2Route>> tier2DispatchCache = new WeakHashMap<>();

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
     * universal projection otherwise.
     *
     * @param resolver verified {@code editor-swing-history} resolver
     * @param edit host Swing {@code UndoableEdit} instance
     * @return projected label, significance, domain, and {@link HistoryEntryDetail}
     */
    public SwingDecodeResult decode(final VerifiedMemberResolver resolver, final Object edit) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(edit, "edit");
        final DecodeBudget budget = new DecodeBudget();
        return decodeInternal(resolver, edit, budget, 0);
    }

    private SwingDecodeResult decodeInternal(
            final VerifiedMemberResolver resolver, final Object edit, final DecodeBudget budget, final int depth) {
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
                final Optional<HistoryEntryDetail> compound = decodeCompound(resolver, edit, label, budget, depth);
                if (compound.isPresent()) {
                    return new SwingDecodeResult(label, significant, domain, compound.orElseThrow(), true);
                }
            }

            final Optional<HistoryEntryDetail> tier2 = decodeTier2(resolver, edit, label);
            if (tier2.isPresent()) {
                return new SwingDecodeResult(label, significant, domain, tier2.orElseThrow(), true);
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

    private Optional<HistoryEntryDetail> decodeTier2(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Class<?> editClass = edit.getClass();
        if (editClass.getClassLoader() != resolver.hostClassLoader()) {
            return Optional.empty();
        }
        final Tier2Route route = tier2DispatchTable(resolver).get(editClass.getName());
        if (route == null || !SwingUndoDecoderSupport.authorized(resolver, route.requiredAliases())) {
            return Optional.empty();
        }
        return route.handler().decode(resolver, edit, label);
    }

    private Map<String, Tier2Route> tier2DispatchTable(final VerifiedMemberResolver resolver) {
        synchronized (tier2DispatchCache) {
            final Map<String, Tier2Route> cached = tier2DispatchCache.get(resolver);
            if (cached != null) {
                return cached;
            }
        }
        final Map<String, Tier2Route> built = buildTier2DispatchTable(resolver);
        synchronized (tier2DispatchCache) {
            final Map<String, Tier2Route> existing = tier2DispatchCache.get(resolver);
            if (existing != null) {
                return existing;
            }
            tier2DispatchCache.put(resolver, built);
            return built;
        }
    }

    private Map<String, Tier2Route> buildTier2DispatchTable(final VerifiedMemberResolver resolver) {
        final Map<String, Tier2Route> routes = new HashMap<>();
        final Tier2RouteRegistrar registrar = (classAlias, requiredAliases, handler) -> {
            if (!hasAllAliases(resolver, requiredAliases) || !resolver.hasAlias(classAlias)) {
                return;
            }
            final StaticSelector selector = resolver.verifiedSelector(classAlias);
            if (selector.kind() != StaticSelector.Kind.CLASS) {
                return;
            }
            routes.putIfAbsent(
                    selector.ownerInternalName().replace('/', '.'), new Tier2Route(requiredAliases, handler));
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

    private Optional<HistoryEntryDetail> decodeCompound(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final DecodeBudget budget,
            final int depth) {
        final Optional<Object> rawList =
                readField(resolver, EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS, edit);
        if (rawList.isEmpty() || !(rawList.orElseThrow() instanceof List<?> childEdits)) {
            return Optional.empty();
        }
        final int total = childEdits.size();
        if (total == 0) {
            return Optional.empty();
        }
        final int limit = Math.min(total, MAX_CHILDREN);
        final List<HistoryEntryDetail> projected = new ArrayList<>(limit);
        boolean truncated = total > limit;
        boolean allFull = true;
        for (int index = 0; index < limit; index++) {
            final Object child = childEdits.get(index);
            if (child == null) {
                truncated = true;
                allFull = false;
                continue;
            }
            final SwingDecodeResult childResult = decodeInternal(resolver, child, budget, depth + 1);
            final HistoryEntryDetail childDetail = childResult.detail();
            if (childDetail.detailLevel() != HistoryAction.DetailLevel.FULL) {
                allFull = false;
            }
            if (childDetail.group().map(HistoryGroup::truncated).orElse(false)) {
                truncated = true;
            }
            projected.add(childDetail);
        }
        final HistoryGroup group = new HistoryGroup(Optional.empty(), total, projected, truncated);
        if (allFull && !truncated && !projected.isEmpty()) {
            return Optional.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(),
                    List.of(),
                    Optional.of(group),
                    Optional.empty()));
        }
        return Optional.of(new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(group),
                Optional.of("history.swing.compound-partial")));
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
        return "History entry";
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

    private static final class DecodeBudget {
        private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        private int nodes;

        boolean enter(final Object node, final int depth) {
            if (depth > MAX_DEPTH || nodes >= MAX_NODES || !visited.add(node)) {
                return false;
            }
            nodes++;
            return true;
        }
    }
}
