/**
 * Controlled shared foundation layer for Cubism Editor object reads, hierarchy edits,
 * geometry/property writes, inspector projections, keyform/morph helpers, and aliases.
 *
 * <p>Internal to {@code :runtime}. Domain sub-packages ({@code editor.texture},
 * {@code editor.parameter}, {@code editor.part}, {@code editor.artmesh}, {@code editor.artpath},
 * {@code editor.warp}) may depend downward on {@code editor.object}, while {@code editor.object}
 * depends downward only on lower-level infrastructure and native bridge packages
 * ({@code editor.bridge}, {@code editor.history}, {@code editor.history.decoder},
 * {@code editor.host}, {@code editor.transaction}, {@code core}, {@code mesh},
 * {@code model}, {@code optimization}) and never depends upward on peer domain sub-packages.</p>
 */
package dev.turboism.adapter.cubism.editor.object;
