package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService;

/** Runtime-internal provider exposing the session-bound Animator parameter bookmark service. */
public interface RuntimeAnimationParameterBookmarkProvider {

    /**
     * Returns a stable service view bound to the active Editor session's verified member resolver.
     *
     * @return session-bound animation parameter bookmark service
     */
    AnimationParameterBookmarkService animationParameterBookmarks();
}
