/**
 * Animation-domain services that operate on the active Cubism animation project.
 *
 * <p>This package hosts the Animator parameter bookmark surface:
 *
 * <pre>{@code
 * AnimationParameterBookmarkService bookmarks =
 *         context.cubism().animationParameterBookmarks();
 * List<ParameterBookmarkSnapshot> snapshots = bookmarks.read(request).bookmarks();
 * }</pre>
 *
 * <p>Every read is a snapshot of the current host state and every write runs inside the Editor
 * Undo envelope, so a bookmark edit is a single undoable step. When no animation project is open
 * the services report an unavailable result instead of failing the caller.
 */
package dev.turboism.sdk.cubism.animation;
