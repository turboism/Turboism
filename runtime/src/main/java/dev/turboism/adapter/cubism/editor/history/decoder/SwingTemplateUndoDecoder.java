package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatNumber;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.Tier2Decode;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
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
 * Read-only Tier-2 decoder for Template transform Swing undo edits ({@code CAffine} matrix
 * {@code m00..m12} before/after).
 *
 * <p>Host template transform edits are pushed via {@code addEdit} on mouse-press before drag
 * mutations run and populate the post-state field lazily on {@code undo()}. This decoder therefore
 * reads post-state exclusively from {@link EditorSwingHistorySliceLoader#TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS}
 * and returns {@link HistoryAction.DetailLevel#PARTIAL} with {@code lazyPostStatePending = true}
 * when only one side is present, allowing event-driven undo transitions to refresh and upgrade to
 * {@link HistoryAction.DetailLevel#FULL}.</p>
 */
final class SwingTemplateUndoDecoder {

    private static final Set<String> REQUIRED_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M00_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M01_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M02_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M10_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M11_ALIAS,
            EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M12_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("TEMPLATE_TRANSFORM");
    }

    static Set<String> declaredProperties() {
        return Set.of("affineMatrix");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of("history.swing.template.transform-partial");
    }

    private static final Set<String> LIVE_TARGET_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_TARGET_ALIAS);

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS,
                REQUIRED_ALIASES,
                this::decodeMatched,
                (resolver, edit, collector) -> {
                    if (authorized(resolver, LIVE_TARGET_ALIASES)) {
                        readField(resolver, EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_TARGET_ALIAS, edit)
                                .ifPresent(collector::recordIdentity);
                    }
                });
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(Tier2Decode::detail);
    }

    Optional<Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, REQUIRED_ALIASES)
                || !isExactInstance(
                        resolver, EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS, edit)) {
            return Optional.empty();
        }
        return decodeMatched(resolver, edit, label, context);
    }

    private Optional<Tier2Decode> decodeMatched(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<String> before = readField(
                        resolver, EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS, edit)
                .flatMap(affine -> formatAffine(resolver, affine));
        final Optional<String> after = readField(
                        resolver, EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS, edit)
                .flatMap(affine -> formatAffine(resolver, affine));
        final HistoryTarget target = new HistoryTarget("TEMPLATE_TRANSFORM", Optional.empty(), Optional.empty());

        if (before.isPresent() && after.isPresent()) {
            final HistoryChange change =
                    HistoryChange.set(0, "affineMatrix", before.orElseThrow(), after.orElseThrow());
            return Optional.of(Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty())));
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("affineMatrix"),
                before,
                after,
                OBJECT_CONTEXT);
        return Optional.of(new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of("history.swing.template.transform-partial")),
                before.isPresent() ^ after.isPresent()));
    }

    private static Optional<String> formatAffine(final VerifiedMemberResolver resolver, final Object affine) {
        final Optional<Object> m00 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M00_ALIAS, affine);
        final Optional<Object> m01 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M01_ALIAS, affine);
        final Optional<Object> m02 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M02_ALIAS, affine);
        final Optional<Object> m10 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M10_ALIAS, affine);
        final Optional<Object> m11 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M11_ALIAS, affine);
        final Optional<Object> m12 = invoke(resolver, EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M12_ALIAS, affine);
        if (m00.isEmpty() || m01.isEmpty() || m02.isEmpty() || m10.isEmpty() || m11.isEmpty() || m12.isEmpty()) {
            return Optional.empty();
        }
        if (!(m00.orElseThrow() instanceof Number n00)
                || !(m01.orElseThrow() instanceof Number n01)
                || !(m02.orElseThrow() instanceof Number n02)
                || !(m10.orElseThrow() instanceof Number n10)
                || !(m11.orElseThrow() instanceof Number n11)
                || !(m12.orElseThrow() instanceof Number n12)) {
            return Optional.empty();
        }
        return Optional.of("[" + formatNumber(n00) + "," + formatNumber(n01) + "," + formatNumber(n02) + ";"
                + formatNumber(n10) + "," + formatNumber(n11) + "," + formatNumber(n12) + "]");
    }
}
