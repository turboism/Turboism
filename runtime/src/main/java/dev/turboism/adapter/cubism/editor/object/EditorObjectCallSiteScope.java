package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.function.Function;

/**
 * Thread-scoped handle reuse helper for {@link GeneratedEditorObjectCallSites}.
 */
final class EditorObjectCallSiteScope {

    private static final EditorCallSiteScope<GeneratedEditorObjectCallSites> SCOPE = new EditorCallSiteScope<>(
            GeneratedEditorObjectCallSites::bind,
            GeneratedEditorObjectCallSites::isClosed,
            GeneratedEditorObjectCallSites::close);

    private EditorObjectCallSiteScope() {}

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorObjectCallSites handles,
            final Function<GeneratedEditorObjectCallSites, T> action) {
        return SCOPE.runWithScope(resolver, handles, action);
    }

    static <T> T withHandles(
            final VerifiedMemberResolver resolver, final Function<GeneratedEditorObjectCallSites, T> action) {
        return SCOPE.withHandles(resolver, action);
    }
}
