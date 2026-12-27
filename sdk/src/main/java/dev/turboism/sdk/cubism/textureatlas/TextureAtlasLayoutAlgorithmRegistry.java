package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Framework registry of texture-atlas layout algorithms. Plugins register their
 * algorithms at enable time; the runtime dialog contribution lists them and the
 * runtime routes the native automatic-layout invocation to the selected
 * algorithm.
 *
 * <p>The runtime owns the registry, selection state, and dispatch. Each registration
 * stays active until its {@link Registration} closes or the owning plugin disables.
 * Dispatch resolves the selected algorithm at invocation time. If the selection is
 * missing, unregistered, unloaded, or returns a {@code null} planner, the runtime
 * falls back to host native packing. Planner exceptions also fall back natively so
 * plugin failures never escape into the host.</p>
 */
@CubismEditor
public interface TextureAtlasLayoutAlgorithmRegistry {

    /**
     * Registers an algorithm. Replacing an existing id is allowed; closing the
     * returned registration removes only that exact registration generation.
     * The registry rejects {@code null} algorithms and the reserved
     * {@link TextureAtlasLayoutSelection#NATIVE_ALGORITHM_ID}, which always
     * designates host native packing. Registration never selects the algorithm;
     * selection comes from the native dialog or {@link
     * #select(TextureAtlasLayoutSelection)}.
     *
     * @param algorithm the algorithm
     * @return the register
     */
    Registration register(TextureAtlasLayoutAlgorithm algorithm);

    /**
     * Finds a registered algorithm by id, if present.
     *
     * @param id the ID
     * @return an optional find
     */
    Optional<TextureAtlasLayoutAlgorithm> find(String id);

    /**
     * All registered algorithms, in registration order.
     *
     * @return the algorithms
     */
    List<TextureAtlasLayoutAlgorithm> algorithms();

    /**
     * Returns the current automatic-layout selection.
     *
     * <p>The selection is runtime-owned user state, persisted across restarts.
     * A {@code null} algorithm id means the native default; an id that is not
     * currently registered remains stored and resolves to the native algorithm
     * until a matching registration exists.</p>
     *
     * <p>The default implementation reports the native default; it is used by
     * environments without a runtime selection authority.</p>
     *
     * @return the selection
     */
    default TextureAtlasLayoutSelection selection() {
        return TextureAtlasLayoutSelection.nativeDefault();
    }

    /**
     * Requests an automatic-layout selection.
     *
     * <p>This is a request against runtime-owned state, not a registration-side
     * effect: the runtime persists it, the native dialog may overwrite it, and an
     * unknown id is stored as-is and falls back natively at dispatch. Pass
     * {@link TextureAtlasLayoutSelection#nativeDefault()} (or a selection with a
     * {@code null} algorithm id) to restore the native algorithm. The runtime
     * applies the change immediately for the next invocation.</p>
     *
     * <p>The default implementation accepts and ignores the request.</p>
     *
     * @throws NullPointerException if {@code selection} is null
     * @param selection the selection
     */
    default void select(final TextureAtlasLayoutSelection selection) {
        Objects.requireNonNull(selection, "selection");
    }

    /**
     * Requests a selection only when no prior selection exists (neither a plugin
     * algorithm nor an explicit native choice). One-time migrations use this atomic
     * check so an earlier or concurrent explicit {@code select(...)} call, including
     * {@link TextureAtlasLayoutSelection#nativeDefault()}, always wins.
     *
     * <p>The default implementation performs a best-effort check-then-select;
     * the runtime registry applies the check and mutation atomically.</p>
     *
     * @return true when the selection was applied, false when a selection
     *     already existed
     * @throws NullPointerException if {@code selection} is null
     * @param selection the selection
     */
    default boolean selectIfUnset(final TextureAtlasLayoutSelection selection) {
        Objects.requireNonNull(selection, "selection");
        if (selection().algorithmId() != null) {
            return false;
        }
        select(selection);
        return true;
    }

    /**
     * Returns a snapshot of the connection-scoped dialog options stored on this
     * registry, keyed by option key.
     *
     * <p>Plugins use this non-global handoff together with
     * {@link #seedDialogOptions(Map)} to share persisted dialog option state with
     * the runtime automatic-layout dialog without mutating JVM-wide
     * {@link System#getProperties()}.</p>
     *
     * <p>The default implementation returns an empty map.</p>
     *
     * @return an unmodifiable snapshot of the current dialog options
     */
    default Map<String, String> dialogOptions() {
        return Map.of();
    }

    /**
     * Seeds connection-scoped dialog options for keys that are not already present
     * in this registry.
     *
     * <p>Existing entries are preserved so user edits or earlier seeds are never
     * overwritten when a plugin enables.</p>
     *
     * <p>The default implementation validates {@code options} and ignores the call.</p>
     *
     * @param options map of non-blank option keys to non-null option values
     * @throws NullPointerException if {@code options}, any key, or any value is null
     * @throws IllegalArgumentException if any key is blank
     */
    default void seedDialogOptions(final Map<String, String> options) {
        Objects.requireNonNull(options, "options");
        for (final Map.Entry<String, String> entry : options.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "key");
            Objects.requireNonNull(entry.getValue(), "value");
            if (key.isBlank()) {
                throw new IllegalArgumentException("key must not be blank");
            }
        }
    }

    /**
     * Reports whether a live runtime backend backs this registry.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this registry's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static TextureAtlasLayoutAlgorithmRegistry unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Sentinel returned by {@link #unavailable()}: registration throws a stable
     * {@link UnsupportedOperationException} matching the other unavailable registries,
     * and reads report empty; probe with {@link #isAvailable()} first.
     */
    enum Unavailable implements TextureAtlasLayoutAlgorithmRegistry {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration register(final TextureAtlasLayoutAlgorithm algorithm) {
            Objects.requireNonNull(algorithm, "algorithm");
            throw new UnsupportedOperationException("texture atlas algorithm registry is unavailable");
        }

        @Override
        public Optional<TextureAtlasLayoutAlgorithm> find(final String id) {
            return Optional.empty();
        }

        @Override
        public List<TextureAtlasLayoutAlgorithm> algorithms() {
            return List.of();
        }
    }
}
