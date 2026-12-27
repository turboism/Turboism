package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;

/**
 * Single fail-closed entry point for unwrapping the active animation scene context from the host
 * application controller ({@code app -> viewContext (scene-view) -> sceneDoc (scene-document) ->
 * animationContent / animation}).
 */
final class ActiveSceneContextResolver {

    private final VerifiedMemberResolver resolver;
    private final String appInstanceAlias;

    ActiveSceneContextResolver(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
    }

    boolean hasSceneDocumentAliases() {
        return resolver.hasAlias(appInstanceAlias)
                && resolver.hasAlias(Aliases.CANVAS_CURRENT_VIEW_CONTEXT)
                && resolver.hasAlias(Aliases.CANVAS_SCENE_VIEW)
                && resolver.hasAlias(Aliases.CANVAS_SCENE_DOC)
                && resolver.hasAlias(Aliases.FILE_SCENE_DOCUMENT);
    }

    boolean hasSceneContentAliases() {
        return hasSceneDocumentAliases() && resolver.hasAlias(Aliases.FILE_SCENE_CONTENT);
    }

    boolean hasSceneAnimationAliases() {
        return hasSceneDocumentAliases() && resolver.hasAlias(VerifiedEditorFileCommandOperations.SCENE_ANIMATION);
    }

    void requireSceneDocumentSelectors() {
        VerifiedCommandSupport.requireResolvable(
                resolver,
                appInstanceAlias,
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_SCENE_VIEW,
                Aliases.CANVAS_SCENE_DOC,
                Aliases.FILE_SCENE_DOCUMENT);
    }

    void requireSceneContentSelectors() {
        requireSceneDocumentSelectors();
        VerifiedCommandSupport.requireResolvable(resolver, Aliases.FILE_SCENE_CONTENT);
    }

    Object activeSceneDocument() {
        final Object app = resolver.invokeStatic(appInstanceAlias);
        if (app == null) {
            return null;
        }
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        return sceneDocument(viewContext);
    }

    Object sceneDocument(final Object viewContext) {
        if (viewContext == null || !resolver.isInstance(Aliases.CANVAS_SCENE_VIEW, viewContext)) {
            return null;
        }
        final Object sceneDoc = resolver.invoke(Aliases.CANVAS_SCENE_DOC, viewContext);
        if (sceneDoc == null || !resolver.isInstance(Aliases.FILE_SCENE_DOCUMENT, sceneDoc)) {
            return null;
        }
        return sceneDoc;
    }

    Object animationContent(final Object sceneDoc) {
        if (sceneDoc == null || !resolver.isInstance(Aliases.FILE_SCENE_DOCUMENT, sceneDoc)) {
            return null;
        }
        return resolver.invoke(Aliases.FILE_SCENE_CONTENT, sceneDoc);
    }

    Object animation(final Object sceneDoc) {
        if (sceneDoc == null || !resolver.isInstance(Aliases.FILE_SCENE_DOCUMENT, sceneDoc)) {
            return null;
        }
        return resolver.invoke(VerifiedEditorFileCommandOperations.SCENE_ANIMATION, sceneDoc);
    }

    Object activeAnimation() {
        final Object sceneDoc = activeSceneDocument();
        return sceneDoc == null ? null : animation(sceneDoc);
    }
}
