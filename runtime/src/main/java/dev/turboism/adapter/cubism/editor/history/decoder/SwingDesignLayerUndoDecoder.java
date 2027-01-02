package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatValue;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.fullDetail;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.partialDetail;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Design Layer sub-editor Swing undo edits.
 */
final class SwingDesignLayerUndoDecoder {

    private static final String REORDER_CLASS =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.class";
    private static final String REORDER_LAYER_REF =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.layer-ref";
    private static final String REORDER_BEFORE =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.before-index";
    private static final String REORDER_AFTER =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.after-index";

    private static final String REF_MEMBER_CLASS =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.class";
    private static final String REF_MEMBER_LAYER_REF =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.layer-ref";
    private static final String REF_MEMBER_INDEX =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.index";
    private static final String REF_MEMBER_ADDED =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.added";

    private static final String LAYER_MEMBER_CLASS =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.class";
    private static final String LAYER_MEMBER_LAYER =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.layer";
    private static final String LAYER_MEMBER_INDEX =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.index";
    private static final String LAYER_MEMBER_ADDED =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.added";

    private static final String REF_STATE_CLASS =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.class";
    private static final String REF_STATE_TARGET =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.target";
    private static final String REF_STATE_BEFORE =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.before";
    private static final String REF_STATE_AFTER =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.after";

    private static final String LAYER_STATE_CLASS =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.class";
    private static final String LAYER_STATE_TARGET =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.target";
    private static final String LAYER_STATE_BEFORE =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.before";
    private static final String LAYER_STATE_AFTER =
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.after";

    private static final Set<String> REORDER_ALIASES =
            Set.of(REORDER_CLASS, REORDER_LAYER_REF, REORDER_BEFORE, REORDER_AFTER);
    private static final Set<String> REF_MEMBER_ALIASES =
            Set.of(REF_MEMBER_CLASS, REF_MEMBER_LAYER_REF, REF_MEMBER_INDEX, REF_MEMBER_ADDED);
    private static final Set<String> LAYER_MEMBER_ALIASES =
            Set.of(LAYER_MEMBER_CLASS, LAYER_MEMBER_LAYER, LAYER_MEMBER_INDEX, LAYER_MEMBER_ADDED);
    private static final Set<String> REF_STATE_ALIASES =
            Set.of(REF_STATE_CLASS, REF_STATE_TARGET, REF_STATE_BEFORE, REF_STATE_AFTER);
    private static final Set<String> LAYER_STATE_ALIASES =
            Set.of(LAYER_STATE_CLASS, LAYER_STATE_TARGET, LAYER_STATE_BEFORE, LAYER_STATE_AFTER);

    private static final Set<String> LAYER_STATE_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.DESIGN_LAYER_LAYER_REF_METHOD_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("DESIGN_LAYER");
    }

    static Set<String> declaredProperties() {
        return Set.of("layerOrder", "layerIndex", "layerState");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.design-layer.reorder-partial",
                "history.swing.design-layer.membership-partial",
                "history.swing.design-layer.state-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(REORDER_CLASS, REORDER_ALIASES, this::decodeReorder);
        registrar.register(
                REF_MEMBER_CLASS,
                REF_MEMBER_ALIASES,
                (resolver, edit, label) -> decodeMembership(
                        resolver, edit, label, REF_MEMBER_ALIASES, REF_MEMBER_INDEX, REF_MEMBER_ADDED));
        registrar.register(
                LAYER_MEMBER_CLASS,
                LAYER_MEMBER_ALIASES,
                (resolver, edit, label) -> decodeMembership(
                        resolver, edit, label, LAYER_MEMBER_ALIASES, LAYER_MEMBER_INDEX, LAYER_MEMBER_ADDED));
        registrar.registerContextual(
                REF_STATE_CLASS,
                REF_STATE_ALIASES,
                (resolver, edit, label, context) -> decodeStateChange(
                        resolver,
                        edit,
                        label,
                        context,
                        REF_STATE_ALIASES,
                        REF_STATE_TARGET,
                        REF_STATE_BEFORE,
                        REF_STATE_AFTER,
                        false),
                (resolver, edit, collector) ->
                        readField(resolver, REF_STATE_TARGET, edit).ifPresent(collector::recordIdentity));
        registrar.registerContextual(
                LAYER_STATE_CLASS,
                LAYER_STATE_ALIASES,
                (resolver, edit, label, context) -> decodeStateChange(
                        resolver,
                        edit,
                        label,
                        context,
                        LAYER_STATE_ALIASES,
                        LAYER_STATE_TARGET,
                        LAYER_STATE_BEFORE,
                        LAYER_STATE_AFTER,
                        true),
                this::extractLayerStateTarget);
    }

    private void extractLayerStateTarget(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final SwingUndoDecoderRegistry.LiveTargetCollector collector) {
        final Optional<Object> layer = readField(resolver, LAYER_STATE_TARGET, edit);
        if (layer.isEmpty()) {
            return;
        }
        final Object layerObj = layer.orElseThrow();
        collector.recordIdentity(layerObj);
        if (authorized(resolver, LAYER_STATE_LIVE_ALIASES)) {
            invoke(resolver, EditorSwingHistorySliceLoader.DESIGN_LAYER_LAYER_REF_METHOD_ALIAS, layerObj)
                    .ifPresent(collector::recordIdentity);
        }
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(SwingUndoDecoderRegistry.Tier2Decode::detail);
    }

    Optional<SwingUndoDecoderRegistry.Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (isExactInstance(resolver, REORDER_CLASS, edit)) {
            return decodeReorder(resolver, edit, label).map(SwingUndoDecoderRegistry.Tier2Decode::of);
        }
        if (isExactInstance(resolver, REF_MEMBER_CLASS, edit)) {
            return decodeMembership(resolver, edit, label, REF_MEMBER_ALIASES, REF_MEMBER_INDEX, REF_MEMBER_ADDED)
                    .map(SwingUndoDecoderRegistry.Tier2Decode::of);
        }
        if (isExactInstance(resolver, LAYER_MEMBER_CLASS, edit)) {
            return decodeMembership(resolver, edit, label, LAYER_MEMBER_ALIASES, LAYER_MEMBER_INDEX, LAYER_MEMBER_ADDED)
                    .map(SwingUndoDecoderRegistry.Tier2Decode::of);
        }
        if (isExactInstance(resolver, REF_STATE_CLASS, edit)) {
            return decodeStateChange(
                    resolver,
                    edit,
                    label,
                    context,
                    REF_STATE_ALIASES,
                    REF_STATE_TARGET,
                    REF_STATE_BEFORE,
                    REF_STATE_AFTER,
                    false);
        }
        if (isExactInstance(resolver, LAYER_STATE_CLASS, edit)) {
            return decodeStateChange(
                    resolver,
                    edit,
                    label,
                    context,
                    LAYER_STATE_ALIASES,
                    LAYER_STATE_TARGET,
                    LAYER_STATE_BEFORE,
                    LAYER_STATE_AFTER,
                    true);
        }
        return Optional.empty();
    }

    private Optional<HistoryEntryDetail> decodeReorder(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, REORDER_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.empty(), Optional.empty());
        final Optional<Object> before = readField(resolver, REORDER_BEFORE, edit);
        final Optional<Object> after = readField(resolver, REORDER_AFTER, edit);
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(
                            0,
                            "layerOrder",
                            String.valueOf(before.orElseThrow()),
                            String.valueOf(after.orElseThrow())))));
        }
        return Optional.of(partialDetail(label, target, "layerState", "history.swing.design-layer.reorder-partial"));
    }

    private Optional<HistoryEntryDetail> decodeMembership(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final Set<String> requiredAliases,
            final String indexAlias,
            final String addedAlias) {
        if (!authorized(resolver, requiredAliases)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.empty(), Optional.empty());
        final Optional<Object> index = readField(resolver, indexAlias, edit);
        final Optional<Object> added = readField(resolver, addedAlias, edit);
        if (index.isPresent() && added.isPresent() && added.orElseThrow() instanceof Boolean isAdded) {
            final String value = String.valueOf(index.orElseThrow());
            final HistoryChange change = new HistoryChange(
                    isAdded ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                    Optional.of(0),
                    Optional.of("layerIndex"),
                    isAdded ? Optional.empty() : Optional.of(value),
                    isAdded ? Optional.of(value) : Optional.empty(),
                    OBJECT_CONTEXT);
            return Optional.of(fullDetail(label, target, List.of(change)));
        }
        return Optional.of(partialDetail(label, target, "layerState", "history.swing.design-layer.membership-partial"));
    }

    private Optional<SwingUndoDecoderRegistry.Tier2Decode> decodeStateChange(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context,
            final Set<String> requiredAliases,
            final String targetAlias,
            final String beforeAlias,
            final String afterAlias,
            final boolean resolveViaLayerRef) {
        if (!authorized(resolver, requiredAliases)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.empty(), Optional.empty());
        final Optional<String> before =
                readField(resolver, beforeAlias, edit).flatMap(value -> formatValue(resolver, value));
        final Optional<Object> afterField = readField(resolver, afterAlias, edit);
        final Optional<Object> resolvedAfter;
        if (afterField.isPresent()) {
            resolvedAfter = afterField;
        } else if (context == SwingUndoDecodeContext.ADD_EDIT_TIP) {
            final Optional<Object> targetObj = readField(resolver, targetAlias, edit);
            if (resolveViaLayerRef) {
                resolvedAfter = authorized(resolver, LAYER_STATE_LIVE_ALIASES)
                        ? targetObj.flatMap(layer -> invoke(
                                resolver, EditorSwingHistorySliceLoader.DESIGN_LAYER_LAYER_REF_METHOD_ALIAS, layer))
                        : Optional.empty();
            } else {
                resolvedAfter = targetObj;
            }
        } else {
            resolvedAfter = Optional.empty();
        }
        final Optional<String> after = resolvedAfter.flatMap(value -> formatValue(resolver, value));
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(SwingUndoDecoderRegistry.Tier2Decode.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(0, "layerState", before.orElseThrow(), after.orElseThrow())))));
        }
        final boolean lazyPending = before.isPresent() ^ after.isPresent();
        return Optional.of(new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("layerState"),
                                before,
                                after,
                                OBJECT_CONTEXT)),
                        Optional.empty(),
                        Optional.of("history.swing.design-layer.state-partial")),
                lazyPending));
    }
}
