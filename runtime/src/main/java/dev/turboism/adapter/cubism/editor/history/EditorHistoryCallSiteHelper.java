package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.function.Function;

final class EditorHistoryCallSiteHelper {
    private EditorHistoryCallSiteHelper() {}

    static <T> T withHandles(
            final VerifiedMemberResolver resolver,
            final Function<GeneratedEditorHistoryRuntimeCallSites, T> operation) {
        try (GeneratedEditorHistoryRuntimeCallSites handles = GeneratedEditorHistoryRuntimeCallSites.bind(resolver)) {
            return operation.apply(handles);
        }
    }

    static boolean isHistoryManager(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorHistoryManagerClass().isInstance(manager));
    }

    static Object invokeManagerEntries(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorHistoryManagerEntries().invoke(manager));
    }

    static Object invokeManagerPosition(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorHistoryManagerPosition().invoke(manager));
    }

    static Object invokeManagerCanUndo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorHistoryManagerCanUndo().invoke(manager));
    }

    static Object invokeManagerCanRedo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorHistoryManagerCanRedo().invoke(manager));
    }

    static boolean isHistoryEntry(final VerifiedMemberResolver resolver, final Object entry) {
        return withHandles(resolver, h -> h.editorHistoryEntryClass().isInstance(entry));
    }

    static Object invokeEntryPresentationName(final VerifiedMemberResolver resolver, final Object entry) {
        return withHandles(resolver, h -> h.editorHistoryEntryPresentationName().invoke(entry));
    }

    static Object invokeEntrySignificant(final VerifiedMemberResolver resolver, final Object entry) {
        return withHandles(resolver, h -> h.editorHistoryEntrySignificant().invoke(entry));
    }

    static Object invokeSwingInterfaceEdits(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(
                resolver, h -> h.editorSwingHistoryManagerInterfaceEdits().invoke(manager));
    }

    static Object invokeSwingInterfaceCanUndo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(
                resolver, h -> h.editorSwingHistoryManagerInterfaceCanUndo().invoke(manager));
    }

    static Object invokeSwingInterfaceCanRedo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(
                resolver, h -> h.editorSwingHistoryManagerInterfaceCanRedo().invoke(manager));
    }

    static Object invokeSwingLegacyEdits(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorSwingHistoryManagerEdits().invoke(manager));
    }

    static Object invokeSwingLegacyCanUndo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorSwingHistoryManagerCanUndo().invoke(manager));
    }

    static Object invokeSwingLegacyCanRedo(final VerifiedMemberResolver resolver, final Object manager) {
        return withHandles(resolver, h -> h.editorSwingHistoryManagerCanRedo().invoke(manager));
    }
}
