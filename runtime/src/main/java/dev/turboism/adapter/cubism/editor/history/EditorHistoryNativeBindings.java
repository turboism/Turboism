package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import java.util.Objects;

/**
 * Resolves the active document's native Undo manager through admitted selectors only.
 *
 * <p>This is the same binding the history snapshot uses; it exists separately so the ingress and
 * the snapshot cannot drift into two different notions of "the active document's history".</p>
 */
public final class EditorHistoryNativeBindings {

    private EditorHistoryNativeBindings() {}

    /**
     * Resolves the native Undo manager of the active {@code IDocument} (Modeling, Animation scene,
     * GameData, Physics settings, or LayeredImage).
     *
     * @param resolver the verified editor-model resolver of the active connection
     * @return the admitted {@code CUndoManager} instance
     * @throws IllegalStateException when no admitted document or no history manager is available;
     *     callers must treat this as "no history capture right now" rather than as a failure
     */
    public static Object undoManager(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final Object app = EditorHistoryCallSiteHelper.withHandles(
                resolver, h -> h.editorModelAppControllerInstance().invokeStatic());
        final Object document = EditorHistoryCallSiteHelper.withHandles(
                resolver, h -> h.editorModelAppControllerCurrentDocument().invoke(app));
        if (document == null || !isAdmittedDocument(resolver, document)) {
            throw new IllegalStateException("Active document is unavailable");
        }
        final Object manager = EditorHistoryCallSiteHelper.withHandles(
                resolver, h -> h.editorHistoryDocumentUndoManager().invoke(document));
        if (!EditorHistoryCallSiteHelper.withHandles(
                resolver, h -> h.editorHistoryManagerClass().isInstance(manager))) {
            throw new IllegalStateException("Active history manager is unavailable");
        }
        return manager;
    }

    static boolean isAdmittedDocument(final VerifiedMemberResolver resolver, final Object document) {
        if (resolver.hasAlias(EditorHistoryReadSelectorContract.DOCUMENT_CLASS_ALIAS)) {
            return EditorHistoryCallSiteHelper.withHandles(
                    resolver, h -> h.editorHistoryDocumentClass().isInstance(document));
        }
        return EditorHistoryCallSiteHelper.withHandles(
                resolver, h -> h.editorModelModelingDocumentClass().isInstance(document));
    }
}
