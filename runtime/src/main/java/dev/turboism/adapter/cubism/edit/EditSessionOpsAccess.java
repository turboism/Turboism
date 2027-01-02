package dev.turboism.adapter.cubism.edit;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * Session-scoped verified member surface for the editing operation families.
 *
 * <p>One accessor is bound to one admitted session's native binding: {@link #document()},
 * {@link #modelSource()}, and {@link #model()} expose the raw host handles the operation
 * orchestrations navigate from, while the {@code invoke*}/{@code construct}/{@code isInstance}
 * members reach host objects exclusively through verified aliases — the production
 * implementation resolves every call through the {@code VerifiedMemberResolver}, so no
 * operation can touch an unverified member. {@link #authorizesFeature} is the per-operation
 * capability gate every route must run before touching a member.</p>
 *
 * <p>All members run on the host UI thread: callers reach them through
 * {@link EditorEditSessionHost#dispatch}.</p>
 */
public interface EditSessionOpsAccess {

    /**
     * Returns the bound modeling document handle.
     *
     * @return the document
     * @throws IllegalStateException when the session binding went stale
     */
    Object document();

    /**
     * Returns the bound model-source handle.
     *
     * @return the model source
     * @throws IllegalStateException when the session binding went stale
     */
    Object modelSource();

    /**
     * Returns the bound model handle.
     *
     * @return the model
     * @throws IllegalStateException when the session binding went stale
     */
    Object model();

    /**
     * Returns whether the bound verification record admits {@code capabilityId} with every
     * member in {@code aliases}. A missing row or member yields {@code false}; the operation
     * must then fail closed with a typed unavailable error.
     *
     * @param capabilityId the capability id
     * @param aliases the aliases
     * @return {@code true} if authorizes feature succeeds
     */
    boolean authorizesFeature(String capabilityId, Set<String> aliases);

    /**
     * Invokes the verified instance method bound to {@code alias} on {@code target}.
     *
     * @param alias the alias
     * @param target the target
     * @param arguments the arguments
     * @return the invoke
     * @throws RuntimeException when the alias is unverified or the member fails
     */
    Object invoke(String alias, Object target, Object... arguments);

    /**
     * Invokes the verified static method bound to {@code alias}.
     *
     * @param alias the alias
     * @param arguments the arguments
     * @return the invoke static
     */
    Object invokeStatic(String alias, Object... arguments);

    /**
     * Invokes the verified constructor bound to {@code alias}.
     *
     * @param alias the alias
     * @param arguments the arguments
     * @return the construct
     */
    Object construct(String alias, Object... arguments);

    /**
     * Reads the verified static field bound to {@code alias}.
     *
     * @param alias the alias
     * @return the read static field
     */
    Object readStaticField(String alias);

    /**
     * Returns whether {@code value} is an instance of the verified class bound to {@code alias}.
     *
     * @param alias the alias
     * @param value the value
     * @return {@code true} if is instance
     */
    boolean isInstance(String alias, Object value);

    /**
     * Removes BlendShape weight constraints associated with {@code parameterGuid} from a native
     * {@code MorphTargetBlendWeightConstraintSet}.
     *
     * @param constraintSet the constraint set
     * @param parameterGuid the parameter guid
     */
    default void removeMorphConstraints(final Object constraintSet, final Object parameterGuid) {
        // Default no-op; production VerifiedOpsAccess and test fixtures override to clear constraints.
    }

    /**
     * Returns whether {@code controllableSource} carries a {@code CExtendedInterpolationExtension}.
     *
     * @param controllableSource the controllable object source
     * @return {@code true} if an extended-interpolation extension is attached
     */
    default boolean hasExtendedInterpolation(final Object controllableSource) {
        if (controllableSource == null) {
            return false;
        }
        final Object raw = invoke("cubism.editor-model.parameter-controllable-source.extensions", controllableSource);
        if (!(raw instanceof java.util.List<?> extensions)) {
            return false;
        }
        for (final Object ext : extensions) {
            if (ext != null && isInstance("cubism.editor-model.extended-interpolation.class", ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Records a {@code CExtendedInterpolationExtension} Undo entry into {@code editToken} when
     * {@code controllableSource} carries the extension.
     *
     * @param controllableSource the controllable object source
     * @param editToken the session group undo token
     * @param label the undo entry label
     */
    default void recordExtendedInterpolationUndo(
            final Object controllableSource, final Object editToken, final String label) {
        if (controllableSource == null || editToken == null) {
            return;
        }
        final Object raw = invoke("cubism.editor-model.parameter-controllable-source.extensions", controllableSource);
        if (!(raw instanceof java.util.List<?> extensions)) {
            return;
        }
        for (final Object ext : extensions) {
            if (ext != null && isInstance("cubism.editor-model.extended-interpolation.class", ext)) {
                final Object extUndo = construct("cubism.editor-model.simple-undo.create", label, ext, null);
                invoke("cubism.editor-model.undo.add", editToken, extUndo, Boolean.TRUE);
                return;
            }
        }
    }

    /**
     * Rebuilds {@code CExtendedInterpolationExtension} form structure and interpolated forms on
     * {@code controllableSource} when the extension is present.
     *
     * @param controllableSource the controllable object source
     */
    default void rebuildExtendedInterpolation(final Object controllableSource) {
        if (controllableSource == null) {
            return;
        }
        final Object raw = invoke("cubism.editor-model.parameter-controllable-source.extensions", controllableSource);
        if (!(raw instanceof java.util.List<?> extensions)) {
            return;
        }
        for (final Object ext : extensions) {
            if (ext != null && isInstance("cubism.editor-model.extended-interpolation.class", ext)) {
                invoke("cubism.editor-model.extended-interpolation.setup-forms", ext, Boolean.FALSE, Boolean.FALSE);
                invoke("cubism.editor-model.extended-interpolation.update-forms", ext, Boolean.TRUE);
                return;
            }
        }
    }

    /**
     * Registers an Undo/Redo listener on {@code editToken} to rebuild {@code
     * CExtendedInterpolationExtension} caches on {@code controllableSource} when the edit group is
     * undone or redone.
     *
     * @param editToken the session group undo token
     * @param controllableSource the controllable object source
     */
    default void registerExtendedInterpolationUndoListener(final Object editToken, final Object controllableSource) {
        // Default no-op; production VerifiedOpsAccess and test fixtures override to attach listeners.
    }

    /**
     * Parses a 6-digit ({@code #RRGGBB}) or 8-digit ({@code #RRGGBBAA}) hex color string (with or
     * without a leading {@code #}) and writes its normalized RGBA channels to the native
     * {@code CFloatColor} target.
     *
     * @param color the native {@code CFloatColor} instance
     * @param hex the hex color string in {@code #RRGGBB} or {@code #RRGGBBAA} form
     * @throws IllegalArgumentException when {@code hex} is not a valid 6- or 8-digit hex color
     */
    default void writeFloatColor(final Object color, final String hex) {
        final String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")) {
            throw new IllegalArgumentException("color must be #RRGGBB or #RRGGBBAA");
        }
        invoke(
                "cubism.editor-model.float-color.set-red",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(0, 2), 16) / 255.0f));
        invoke(
                "cubism.editor-model.float-color.set-green",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(2, 4), 16) / 255.0f));
        invoke(
                "cubism.editor-model.float-color.set-blue",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(4, 6), 16) / 255.0f));
        invoke(
                "cubism.editor-model.float-color.set-alpha",
                color,
                Float.valueOf(digits.length() == 8 ? Integer.parseInt(digits.substring(6, 8), 16) / 255.0f : 1.0f));
    }

    /**
     * Allocates a unique Cubism object ID derived from {@code prefix} and sanitized {@code name},
     * avoiding collisions with IDs extracted from {@code objectSources}.
     *
     * @param objectSources the existing native object sources in the model
     * @param idExtractor extracts the string ID from each object source
     * @param prefix the ID prefix
     * @param name the human-readable object name to sanitize into an ID stem
     * @param kindLabel the object kind label used in the exhaustion error message
     * @return a unique object ID
     * @throws IllegalStateException when all candidate suffixes up to {@code 999_999} are already in use
     */
    default String nextObjectId(
            final Iterable<Object> objectSources,
            final Function<Object, String> idExtractor,
            final String prefix,
            final String name,
            final String kindLabel) {
        final Set<String> existing = new HashSet<>();
        for (final Object source : objectSources) {
            existing.add(idExtractor.apply(source));
        }
        final String base = prefix + name.replaceAll("[^A-Za-z0-9_]+", "_");
        if (!existing.contains(base)) {
            return base;
        }
        for (int suffix = 2; suffix < 1_000_000; suffix++) {
            final String candidate = base + "_" + suffix;
            if (!existing.contains(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not allocate a unique Cubism " + kindLabel + " ID.");
    }

    /**
     * Triggers Cubism's model-source verification pass for the bound session model.
     */
    default void verifyModel() {
        invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource(), Boolean.TRUE, null, Integer.valueOf(2), null);
    }
}
