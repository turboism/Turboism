package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
                        resolver,
                        edit,
                        label,
                        REF_MEMBER_ALIASES,
                        REF_MEMBER_LAYER_REF,
                        REF_MEMBER_INDEX,
                        REF_MEMBER_ADDED));
        registrar.register(
                LAYER_MEMBER_CLASS,
                LAYER_MEMBER_ALIASES,
                (resolver, edit, label) -> decodeMembership(
                        resolver,
                        edit,
                        label,
                        LAYER_MEMBER_ALIASES,
                        LAYER_MEMBER_LAYER,
                        LAYER_MEMBER_INDEX,
                        LAYER_MEMBER_ADDED));
        registrar.register(
                REF_STATE_CLASS,
                REF_STATE_ALIASES,
                (resolver, edit, label) -> decodeStateChange(
                        resolver, edit, label, REF_STATE_ALIASES, REF_STATE_TARGET, REF_STATE_BEFORE, REF_STATE_AFTER));
        registrar.register(
                LAYER_STATE_CLASS,
                LAYER_STATE_ALIASES,
                (resolver, edit, label) -> decodeStateChange(
                        resolver,
                        edit,
                        label,
                        LAYER_STATE_ALIASES,
                        LAYER_STATE_TARGET,
                        LAYER_STATE_BEFORE,
                        LAYER_STATE_AFTER));
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (isExactInstance(resolver, REORDER_CLASS, edit)) {
            return decodeReorder(resolver, edit, label);
        }
        if (isExactInstance(resolver, REF_MEMBER_CLASS, edit)) {
            return decodeMembership(
                    resolver,
                    edit,
                    label,
                    REF_MEMBER_ALIASES,
                    REF_MEMBER_LAYER_REF,
                    REF_MEMBER_INDEX,
                    REF_MEMBER_ADDED);
        }
        if (isExactInstance(resolver, LAYER_MEMBER_CLASS, edit)) {
            return decodeMembership(
                    resolver,
                    edit,
                    label,
                    LAYER_MEMBER_ALIASES,
                    LAYER_MEMBER_LAYER,
                    LAYER_MEMBER_INDEX,
                    LAYER_MEMBER_ADDED);
        }
        if (isExactInstance(resolver, REF_STATE_CLASS, edit)) {
            return decodeStateChange(
                    resolver, edit, label, REF_STATE_ALIASES, REF_STATE_TARGET, REF_STATE_BEFORE, REF_STATE_AFTER);
        }
        if (isExactInstance(resolver, LAYER_STATE_CLASS, edit)) {
            return decodeStateChange(
                    resolver,
                    edit,
                    label,
                    LAYER_STATE_ALIASES,
                    LAYER_STATE_TARGET,
                    LAYER_STATE_BEFORE,
                    LAYER_STATE_AFTER);
        }
        return Optional.empty();
    }

    private Optional<HistoryEntryDetail> decodeReorder(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, REORDER_ALIASES)) {
            return Optional.empty();
        }
        final Optional<String> id =
                readField(resolver, REORDER_LAYER_REF, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", id, Optional.empty());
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
        return Optional.of(partialDetail(label, target, "history.swing.design-layer.reorder-partial"));
    }

    private Optional<HistoryEntryDetail> decodeMembership(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final Set<String> requiredAliases,
            final String targetAlias,
            final String indexAlias,
            final String addedAlias) {
        if (!authorized(resolver, requiredAliases)) {
            return Optional.empty();
        }
        final Optional<String> id = readField(resolver, targetAlias, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", id, Optional.empty());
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
        return Optional.of(partialDetail(label, target, "history.swing.design-layer.membership-partial"));
    }

    private Optional<HistoryEntryDetail> decodeStateChange(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final Set<String> requiredAliases,
            final String targetAlias,
            final String beforeAlias,
            final String afterAlias) {
        if (!authorized(resolver, requiredAliases)) {
            return Optional.empty();
        }
        final Optional<String> id = readField(resolver, targetAlias, edit).flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", id, Optional.empty());
        final Optional<String> before =
                readField(resolver, beforeAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> after =
                readField(resolver, afterAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(0, "layerState", before.orElseThrow(), after.orElseThrow()))));
        }
        return Optional.of(partialDetail(label, target, "history.swing.design-layer.state-partial"));
    }

    private static HistoryEntryDetail fullDetail(
            final String label, final HistoryTarget target, final List<HistoryChange> changes) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                changes,
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail partialDetail(
            final String label, final HistoryTarget target, final String degradationCode) {
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("layerState"),
                        Optional.empty(),
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of(degradationCode));
    }
}
