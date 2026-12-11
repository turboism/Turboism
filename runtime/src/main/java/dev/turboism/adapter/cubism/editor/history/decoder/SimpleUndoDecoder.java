package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.List;

/** Decodes only exact {@code SimpleUndo} snapshots backed by a reviewed domain descriptor. */
final class SimpleUndoDecoder implements NativeHistoryDecoder {
    private static final int ROOT_DEPTH = 0;

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object target = resolver.invoke("cubism.editor-history.semantic.simple.target", entry);
        final Object undo = resolver.invoke("cubism.editor-history.semantic.simple.undo", entry);
        final Object redo = resolver.invoke("cubism.editor-history.semantic.simple.redo", entry);
        final ListUndoDecoder.FormFamily family = ListUndoDecoder.FormFamily.of(resolver, undo);
        if (family == null || !family.isInstance(resolver, target)) {
            return BasicDataUndoDecoder.tryDecode(entry, label, target, undo, redo, context)
                    .orElseGet(() -> NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped"));
        }
        // The host stores no post state when an entry is committed: SimpleUndo's constructor
        // assigns targetData and undoData only, and redoData is filled in lazily inside undo().
        // A freshly committed entry therefore has to be compared against the live target, and only
        // the decode context can say whether that value is still this entry's own result rather
        // than a later edit's.
        final Object post;
        if (redo != null) {
            post = redo;
        } else if (context.mayReadLiveTarget(entry) && family.isInstance(resolver, target)) {
            post = target;
        } else {
            if (family == ListUndoDecoder.FormFamily.WARP_DEFORMER && depth > ROOT_DEPTH) {
                return ListUndoDecoder.warpTargetWithoutPostState(resolver, context.boundedLabel(label), target);
            }
            return NativeHistoryDecodeResult.unsupported("history.detail.post-state-unavailable");
        }
        if (!family.isInstance(resolver, post)) {
            return NativeHistoryDecodeResult.unsupported("history.detail.value-unsupported");
        }
        return ListUndoDecoder.decodeForms(resolver, context.boundedLabel(label), List.of(undo), List.of(post), family);
    }
}
