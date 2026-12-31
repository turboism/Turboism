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

/**
 * Decodes verified {@code Editor_ArtPathBrush$Undo_AddOrRemoveBrush} and
 * {@code Editor_Extension$Undo_AddOrRemoveExtension} entries.
 */
final class BrushAndExtensionUndoDecoder implements NativeHistoryDecoder {

    private static final String BRUSH_CLASS = "cubism.editor-history.semantic.art-path-brush-add-remove.class";
    private static final String BRUSH_SETTING = "cubism.editor-history.semantic.art-path-brush-add-remove.setting";
    private static final String BRUSH_GUID = "cubism.editor-model.art-path-brush.guid";
    private static final String BRUSH_NAME = "cubism.editor-model.art-path-brush.name";

    private static final String EXT_CLASS = "cubism.editor-history.semantic.editor-extension-add-remove.class";
    private static final String EXT_OWNER = "cubism.editor-history.semantic.editor-extension-add-remove.owner";
    private static final String EXT_GUID = "cubism.editor-history.semantic.extension.guid";

    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    static java.util.Set<String> declaredTargetTypes() {
        return java.util.Set.of(
                "ART_PATH_BRUSH",
                "EXTENSION",
                "DEFORM_PATH",
                "AUTO_YURE",
                "ROTATE_3D",
                "EXTENDED_INTERPOLATION",
                "ART_PATH_BINDING",
                "WARP_BEZIER_EXTENSION");
    }

    static java.util.Set<String> declaredDiagnosticCodes() {
        return java.util.Set.of(
                "history.detail.brush-add-remove-shape-invalid",
                "history.detail.extension-add-remove-shape-invalid",
                "history.detail.native-target-unavailable");
    }

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                BRUSH_CLASS,
                EditorHistorySemanticSelectorContract.ART_PATH_BRUSH_ADD_REMOVE_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeBrush(context.handles(), entry, context.boundedLabel(label)),
                WriterFootprint.writer(BrushAndExtensionUndoDecoder::collectBrushWriterTargets));
        registrar.register(
                EXT_CLASS,
                EditorHistorySemanticSelectorContract.EDITOR_EXTENSION_ADD_REMOVE_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeExtension(context.resolver(), context.handles(), entry, context.boundedLabel(label)),
                WriterFootprint.writer(BrushAndExtensionUndoDecoder::collectExtensionWriterTargets));
    }

    private static void collectBrushWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(BRUSH_SETTING)) {
            collector.abortScan();
            return;
        }
        final Object setting =
                handles.structure().artPathBrushAddRemoveSetting().invoke(entry);
        final Object brush = handles.structure().artPathBrushAddRemoveBrush().invoke(entry);
        if (setting == null || brush == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(setting, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(brush, WriterFootprint.TargetScope.DEFAULT);
    }

    private static void collectExtensionWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(EXT_OWNER)) {
            collector.abortScan();
            return;
        }
        final Object owner =
                handles.structure().editorExtensionAddRemoveOwner().invoke(entry);
        final Object extension =
                handles.structure().editorExtensionAddRemoveExtension().invoke(entry);
        if (owner == null || extension == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(owner, WriterFootprint.TargetScope.DEFAULT);
        // Extension list mutations can add or remove CDeformerOriginalShapeExtension on a deformer,
        // so also conflict with DeformerToolUndoDecoder's ORIGINAL_SHAPE live post-state read.
        collector.recordTarget(owner, WriterFootprint.TargetScope.ORIGINAL_SHAPE);
        collector.recordTarget(extension, WriterFootprint.TargetScope.DEFAULT);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isBrush(resolver, entry) || isExtension(resolver, entry);
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final String boundedLabel = context.boundedLabel(label);
        if (isBrush(resolver, entry)) {
            return decodeBrush(context.handles(), entry, boundedLabel);
        }
        return decodeExtension(resolver, context.handles(), entry, boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeBrush(
            final HistoryDecoderRuntime handles, final Object entry, final String label) {
        final Object rawAdd = handles.structure().artPathBrushAddRemoveIsAdd().invoke(entry);
        if (!(rawAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.brush-add-remove-shape-invalid");
        }
        final Object brush = handles.structure().artPathBrushAddRemoveBrush().invoke(entry);
        final String id = brush == null ? "" : readGuid(handles, brush, BRUSH_GUID);
        final String name =
                brush == null ? "" : ModelTargetProjection.semanticString(safeInvoke(handles, BRUSH_NAME, brush));
        return buildAddOrRemove(
                label,
                isAdd,
                "ART_PATH_BRUSH",
                id.isEmpty() ? Optional.empty() : Optional.of(id),
                name.isEmpty() ? Optional.empty() : Optional.of(name));
    }

    private static NativeHistoryDecodeResult decodeExtension(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String label) {
        final Object rawAdd =
                handles.structure().editorExtensionAddRemoveIsAdd().invoke(entry);
        if (!(rawAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.extension-add-remove-shape-invalid");
        }
        final Object extension =
                handles.structure().editorExtensionAddRemoveExtension().invoke(entry);
        if (extension != null) {
            final Optional<HistoryTarget> domainTarget = safeResolveDomainTarget(resolver, extension);
            if (domainTarget.isPresent()) {
                final HistoryTarget target = domainTarget.orElseThrow();
                return buildAddOrRemove(label, isAdd, target.type(), target.id(), target.displayName());
            }
        }
        final String id = extension == null ? "" : readGuid(handles, extension, EXT_GUID);
        return buildAddOrRemove(
                label, isAdd, "EXTENSION", id.isEmpty() ? Optional.empty() : Optional.of(id), Optional.empty());
    }

    private static Optional<HistoryTarget> safeResolveDomainTarget(
            final VerifiedMemberResolver resolver, final Object extension) {
        try {
            return ModelTargetProjection.resolveDomain(resolver, extension);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static NativeHistoryDecodeResult buildAddOrRemove(
            final String label,
            final boolean isAdd,
            final String targetType,
            final Optional<String> id,
            final Optional<String> displayName) {
        final boolean hasIdentity = id.isPresent() || displayName.isPresent();
        final HistoryTarget target = new HistoryTarget(targetType, id, displayName);
        final HistoryChange change = new HistoryChange(
                isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                hasIdentity ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                hasIdentity ? Optional.empty() : Optional.of("history.detail.native-target-unavailable")));
    }

    private static boolean isBrush(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.ART_PATH_BRUSH_ADD_REMOVE_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(BRUSH_CLASS, entry));
    }

    private static boolean isExtension(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.EDITOR_EXTENSION_ADD_REMOVE_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(EXT_CLASS, entry));
    }

    private static String readGuid(final HistoryDecoderRuntime handles, final Object owner, final String guidAlias) {
        final Object rawGuid = safeInvoke(handles, guidAlias, owner);
        if (rawGuid == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(safeInvoke(handles, GUID_VALUE, rawGuid));
    }

    private static Object safeInvoke(final HistoryDecoderRuntime handles, final String alias, final Object receiver) {
        try {
            return handles.catalogMethod(alias).invoke(receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
