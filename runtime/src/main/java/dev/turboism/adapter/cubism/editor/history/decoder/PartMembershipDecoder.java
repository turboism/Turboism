package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Decoder for the exact native Part-membership entries the Editor itself creates.
 *
 * <p>A native Parts-tree drag is performed by the host, not by Turboism, so its history row would
 * otherwise carry only the host label. Both {@code Editor_Part$Undo_AddOrRemovePartChild} and
 * {@code ACParameterControllableHandler$Undo_AddOrRemovePartChild} expose the Part the child joins
 * or leaves and the child itself. The opposite endpoint is genuinely not part of this entry, so it
 * stays {@link HistoryRelationChange.State#UNKNOWN} rather than being guessed, and the row is
 * reported as {@code PARTIAL}. {@link GroupUndoDecoder} combines the sibling remove/join entries of
 * one host edit into the full previous-and-next relation when both are present.</p>
 */
final class PartMembershipDecoder implements NativeHistoryDecoder {

    private static final List<PartMembershipVariant> VARIANTS = List.of(
            new PartMembershipVariant(
                    "cubism.editor-history.semantic.part-membership.class",
                    GeneratedHistoryDecoderStructureCallSites::partMembershipPart,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipChild,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipIndex,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipIsAdd,
                    EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_REQUIRED_ALIASES),
            new PartMembershipVariant(
                    "cubism.editor-history.semantic.part-membership.handler.class",
                    GeneratedHistoryDecoderStructureCallSites::partMembershipHandlerPart,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipHandlerChild,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipHandlerIndex,
                    GeneratedHistoryDecoderStructureCallSites::partMembershipHandlerIsAdd,
                    EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_HANDLER_REQUIRED_ALIASES));

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        for (final PartMembershipVariant variant : VARIANTS) {
            registrar.register(
                    variant.classAlias(),
                    variant.requiredAliases(),
                    (entry, label, context, depth, registry) -> decodeVariant(entry, label, context, variant),
                    WriterFootprint.writer((resolver, handles, entry, collector) ->
                            collectWriterTargets(handles, entry, variant, collector)));
        }
    }

    private static void collectWriterTargets(
            final HistoryDecoderRuntime handles,
            final Object entry,
            final PartMembershipVariant variant,
            final WriterFootprint.TargetCollector collector) {
        final GeneratedHistoryDecoderStructureCallSites structure = handles.structure();
        final Object part = variant.partGetter().apply(structure).invoke(entry);
        final Object child = variant.childGetter().apply(structure).invoke(entry);
        if (part == null || child == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(part, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(child, WriterFootprint.TargetScope.DEFAULT);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return matchVariant(resolver, entry).isPresent();
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final PartMembershipVariant variant =
                matchVariant(context.resolver(), entry).orElseThrow();
        return decodeVariant(entry, label, context, variant);
    }

    private NativeHistoryDecodeResult decodeVariant(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final PartMembershipVariant variant) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final GeneratedHistoryDecoderStructureCallSites structure = handles.structure();
        final Object rawPart = variant.partGetter().apply(structure).invoke(entry);
        final Object rawChild = variant.childGetter().apply(structure).invoke(entry);
        variant.indexGetter().apply(structure).invoke(entry);
        final Object rawIsAdd = variant.isAddGetter().apply(structure).invoke(entry);
        if (!(rawIsAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.part-membership-shape-invalid");
        }
        if (rawPart == null || rawChild == null) {
            return NativeHistoryDecodeResult.failed("history.detail.part-membership-target-unavailable");
        }
        final Optional<HistoryTarget> child = PartMembershipRelations.target(resolver, rawChild);
        final Optional<HistoryTarget> part = PartMembershipRelations.partTarget(resolver, rawPart);
        if (child.isEmpty() || part.isEmpty()) {
            return NativeHistoryDecodeResult.failed("history.detail.part-membership-target-unavailable");
        }
        final HistoryTarget childTarget = child.orElseThrow();
        final HistoryTarget partTarget = part.orElseThrow();
        if (PartMembershipRelations.sameIdentity(childTarget, partTarget)) {
            return NativeHistoryDecodeResult.failed("history.detail.part-membership-self-target");
        }
        final HistoryRelationChange.Endpoint endpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(partTarget));
        final HistoryRelationChange relation = isAdd
                ? new HistoryRelationChange(
                        HistoryRelationChange.Kind.PART_MEMBERSHIP, PartMembershipRelations.unknownEndpoint(), endpoint)
                : new HistoryRelationChange(
                        HistoryRelationChange.Kind.PART_MEMBERSHIP,
                        endpoint,
                        PartMembershipRelations.unknownEndpoint());
        return NativeHistoryDecodeResult.decoded(PartMembershipRelations.detail(
                context.boundedLabel(label),
                childTarget,
                relation,
                HistoryAction.DetailLevel.PARTIAL,
                Optional.of(isAdd ? "history.relation.before-unknown" : "history.relation.after-unknown")));
    }

    private static Optional<PartMembershipVariant> matchVariant(
            final VerifiedMemberResolver resolver, final Object entry) {
        return HistoryDecoderRuntime.withHandles(resolver, handles -> {
            for (final PartMembershipVariant variant : VARIANTS) {
                if (NativeHistoryDecoderRegistry.authorized(resolver, variant.requiredAliases())
                        && handles.isExactClass(variant.classAlias(), entry)) {
                    return Optional.of(variant);
                }
            }
            return Optional.empty();
        });
    }

    private record PartMembershipVariant(
            String classAlias,
            Function<GeneratedHistoryDecoderStructureCallSites, VerifiedMethodCallSite> partGetter,
            Function<GeneratedHistoryDecoderStructureCallSites, VerifiedMethodCallSite> childGetter,
            Function<GeneratedHistoryDecoderStructureCallSites, VerifiedMethodCallSite> indexGetter,
            Function<GeneratedHistoryDecoderStructureCallSites, VerifiedMethodCallSite> isAddGetter,
            Set<String> requiredAliases) {}
}
