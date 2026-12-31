package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/** Decodes verified {@code ParamCtrlGroupSet$Undo_AddOrRemoveElement} subclasses (marker and point). */
final class ParamCtrlElementUndoDecoder implements NativeHistoryDecoder {

    private static final String MARKER_CLASS = "cubism.editor-history.semantic.param-ctrl-marker.class";
    private static final String POINT_CLASS = "cubism.editor-history.semantic.param-ctrl-point.class";
    private static final String ELEMENT_OWNER = "cubism.editor-history.semantic.param-ctrl-element.owner";
    private static final String ELEMENT_LIST = "cubism.editor-history.semantic.param-ctrl-element.list";
    private static final String ELEMENT_FIELD = "cubism.editor-history.semantic.param-ctrl-element.element";

    static java.util.Set<String> declaredTargetTypes() {
        return java.util.Set.of("PARAM_CTRL_MARKER", "PARAM_CTRL_POINT");
    }

    static java.util.Set<String> declaredDiagnosticCodes() {
        return java.util.Set.of("history.detail.param-ctrl-shape-invalid", "history.detail.native-target-unavailable");
    }

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        final WriterFootprint footprint = WriterFootprint.writer(ParamCtrlElementUndoDecoder::collectWriterTargets);
        registrar.register(
                MARKER_CLASS,
                EditorHistorySemanticSelectorContract.PARAM_CTRL_MARKER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) -> decodeElement(
                        context.resolver(),
                        context.handles(),
                        entry,
                        context.boundedLabel(label),
                        "PARAM_CTRL_MARKER"),
                footprint);
        registrar.register(
                POINT_CLASS,
                EditorHistorySemanticSelectorContract.PARAM_CTRL_POINT_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) -> decodeElement(
                        context.resolver(), context.handles(), entry, context.boundedLabel(label), "PARAM_CTRL_POINT"),
                footprint);
    }

    private static void collectWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(ELEMENT_OWNER) || !resolver.hasAlias(ELEMENT_LIST) || !resolver.hasAlias(ELEMENT_FIELD)) {
            collector.abortScan();
            return;
        }
        final Object owner = handles.structure().paramCtrlElementOwnerField().read(entry);
        final Object list = handles.structure().paramCtrlElementListField().read(entry);
        final Object element =
                handles.structure().paramCtrlElementElementField().read(entry);
        if (owner == null || list == null || element == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(owner, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(list, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(element, WriterFootprint.TargetScope.DEFAULT);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isMarker(resolver, entry) || isPoint(resolver, entry);
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final String targetType = isMarker(resolver, entry) ? "PARAM_CTRL_MARKER" : "PARAM_CTRL_POINT";
        return decodeElement(resolver, context.handles(), entry, context.boundedLabel(label), targetType);
    }

    private static NativeHistoryDecodeResult decodeElement(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String boundedLabel,
            final String targetType) {
        final Object rawAdd = handles.structure().paramCtrlElementIsAdd().invoke(entry);
        if (!(rawAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.param-ctrl-shape-invalid");
        }
        final Optional<String> guid = resolveElementGuid(resolver, handles, entry);
        final boolean hasIdentity = guid.isPresent();
        final HistoryTarget target = new HistoryTarget(targetType, guid, Optional.empty());
        final HistoryChange change = new HistoryChange(
                isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                boundedLabel,
                hasIdentity ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                hasIdentity ? Optional.empty() : Optional.of("history.detail.native-target-unavailable")));
    }

    private static Optional<String> resolveElementGuid(
            final VerifiedMemberResolver resolver, final HistoryDecoderRuntime handles, final Object entry) {
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.PARAM_CTRL_ELEMENT_IDENTITY_ALIASES)) {
            return Optional.empty();
        }
        try {
            final Object element =
                    handles.structure().paramCtrlElementElementField().read(entry);
            if (element == null) {
                return Optional.empty();
            }
            final Object rawGuid = handles.structure().paramCtrlElementGetGuid().invoke(entry, element);
            if (rawGuid == null) {
                return Optional.empty();
            }
            final String guid = ModelTargetProjection.semanticString(
                    handles.core().guidValue().invoke(rawGuid));
            return guid.isEmpty() ? Optional.empty() : Optional.of(guid);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean isMarker(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAM_CTRL_MARKER_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(MARKER_CLASS, entry));
    }

    private static boolean isPoint(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAM_CTRL_POINT_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(POINT_CLASS, entry));
    }
}
