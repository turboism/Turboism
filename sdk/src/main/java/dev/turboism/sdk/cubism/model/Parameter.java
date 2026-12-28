package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One Cubism parameter.
 *
 * <p>This is the recommended parameter handle: {@link #getValue()} reads the current Editor
 * authoring value and {@link #setValue(float)} performs a single validated, undoable write.
 * To group several writes into one Editor Undo unit, run them inside {@link
 * dev.turboism.sdk.cubism.CubismFacade#authoringTransactions()}.
 *
 * <p>Other types named like a parameter are not write handles:
 * {@link dev.turboism.sdk.cubism.ParameterSnapshot} is an immutable read snapshot,
 * {@link ParameterDefinition} is an authoring-definition payload for {@link #updateDefinition},
 * {@link dev.turboism.sdk.cubism.core.OwnedParameter} belongs to the detached owned model, and
 * {@link dev.turboism.sdk.cubism.edit.EditParameterNode} is a node of the incubating
 * edit-session structure tree.
 */
@CubismEditor
public interface Parameter {

    /**
     * Returns this parameter's user-editable Cubism display ID, not its native authoring GUID.
     *
     * @return the ID
     */
    ParameterId id();

    /**
     * Returns the Editor-native authoring parameter GUID as opaque text.
     * It is distinct from the display ID and parameter index, and can be matched to ordinary
     * authoring snapshot axis GUIDs. Scope it by document/model and generation; a GUID alone
     * does not make a stale handle valid or authorize editing. Renaming a display ID does not
     * redefine the authoring source identity; deletion and same-ID recreation may change it.
     * No Core-index, display-ID or generated-string fallback is permitted.
     *
     * @throws UnsupportedOperationException when native Editor identity is unavailable,
     * including Core-only or detached implementations without authoring GUID evidence
     * @return the guid
     */
    default String guid() {
        throw new UnsupportedOperationException("Native parameter authoring GUID is unavailable.");
    }

    /**
     * Returns this Parameter's Cubism parameter-palette UI projection.
     *
     * @return the UI
     */
    default ParameterAppearance ui() {
        return ParameterAppearance.unavailable();
    }

    /**
     * Returns this parameter's position within the model's parameter list.
     * @throws UnsupportedOperationException when the backend does not expose the parameter index
     * @return the index
     */
    default int index() {
        throw new UnsupportedOperationException("Cubism parameter index is unavailable.");
    }

    /**
     * Returns the parameter's key values in declaration order.
     * @throws UnsupportedOperationException when the backend does not expose key values
     * @return the key values
     */
    default FloatSequence keyValues() {
        throw new UnsupportedOperationException("Cubism parameter key values are unavailable.");
    }

    /**
     * Returns the user-facing parameter name when the active backend exposes it.
     *
     * <p>The ID is not substituted when a distinct display name is unavailable.</p>
     *
     * @return an optional name
     */
    default Optional<String> name() {
        return Optional.empty();
    }

    /**
     * Returns the version-neutral semantic parameter type.
     *
     * @return the type
     */
    default ParameterType type() {
        return ParameterType.UNKNOWN;
    }

    /**
     * Returns whether the parameter wraps around, or empty when unknown.
     *
     * @return an optional repeat
     */
    default Optional<Boolean> repeat() {
        return Optional.empty();
    }

    /**
     * Returns the parameter's decimal precision, or empty when the backend does not expose it.
     *
     * @return an optional decimal precision
     */
    default OptionalInt decimalPlaces() {
        return OptionalInt.empty();
    }

    /**
     * Returns the host-derived key snap epsilon ({@code (float) Math.pow(0.1, decimalPlaces)}),
     * or empty when the backend does not expose it.
     *
     * @return an optional snap epsilon
     */
    default Optional<Float> snapEpsilon() {
        return Optional.empty();
    }

    /**
     * Returns the host-derived interpolation epsilon ({@code 1.5f * snapEpsilon}), or empty when
     * the backend does not expose it.
     *
     * @return an optional interpolation epsilon
     */
    default Optional<Float> interpolationEpsilon() {
        return Optional.empty();
    }

    /**
     * Returns the parameter's description text, or empty when the backend does not expose it.
     *
     * <p>An explicit empty string ({@code Optional.of("")}) indicates an exposed but empty
     * description.</p>
     *
     * @return an optional description
     */
    default Optional<String> description() {
        return Optional.empty();
    }

    /**
     * Updates this parameter's decimal precision through the Editor authoring undo path.
     *
     * <p>{@code decimalPlaces} must lie within {@code [0, 6]} and derive a {@code snapEpsilon}
     * strictly smaller than {@code maxValue - minValue}.</p>
     *
     * @throws IllegalArgumentException when {@code decimalPlaces} is out of range for this parameter
     * @throws UnsupportedOperationException when the backend does not support decimal precision editing
     * @param decimalPlaces the decimal precision
     */
    default void setDecimalPlaces(final int decimalPlaces) {
        ParameterMetadata.validateDecimalPlaces(decimalPlaces);
        throw new UnsupportedOperationException("Parameter decimal precision editing is unavailable for this backend.");
    }

    /**
     * Updates this parameter's description text through the Editor authoring undo path.
     *
     * @throws NullPointerException when {@code description} is {@code null}
     * @throws UnsupportedOperationException when the backend does not support description editing
     * @param description the description text (empty string clears, never {@code null})
     */
    default void setDescription(final String description) {
        Objects.requireNonNull(description, "description");
        throw new UnsupportedOperationException("Parameter description editing is unavailable for this backend.");
    }

    /**
     * Returns the Editor four-corner combined flag, or empty when the backend
     * does not expose an equivalent property.
     *
     * @return an optional combined
     */
    default Optional<Boolean> combined() {
        return Optional.empty();
    }

    /**
     * Returns the other parameter in this Editor four-corner pair.
     *
     * <p>The pair is structural: the first parameter carries the host Combined marker and
     * the immediately following parameter is its partner. Empty means this parameter is
     * not currently part of a verified pair or the backend cannot expose pair identity.</p>
     *
     * @return an optional combined with
     */
    default Optional<ParameterId> combinedWith() {
        return Optional.empty();
    }

    /**
     * Returns this parameter's generation-bound Editor authoring bindings.
     * @throws UnsupportedOperationException when the backend does not expose parameter bindings
     * @return the get parameter bindings
     */
    default List<ParameterBinding> getParameterBindings() {
        throw new UnsupportedOperationException("Parameter binding projection is unavailable for this backend.");
    }

    /**
     * Creates this parameter's explicit Editor four-corner pairing.
     *
     * <p>The parameter and partner must be unpaired members of the same Editor parameter
     * group. Existing pairs are not silently replaced.</p>
     * @throws UnsupportedOperationException when the backend does not support parameter combining
     * @param partnerId the partner ID
     */
    default void combineWith(final ParameterId partnerId) {
        Objects.requireNonNull(partnerId, "partnerId");
        throw new UnsupportedOperationException("Parameter Combined editing is unavailable for this backend.");
    }

    /**
     * Removes this parameter's current Editor four-corner pairing.
     * @throws UnsupportedOperationException when the backend does not support parameter combining
     */
    default void uncombine() {
        throw new UnsupportedOperationException("Parameter Combined editing is unavailable for this backend.");
    }

    /**
     * Returns whether this parameter is a Blend Shape (morph) parameter.
     *
     * @return {@code true} if is blend shape, otherwise {@code false}
     */
    default boolean isBlendShape() {
        return type() == ParameterType.BLEND_SHAPE;
    }

    /**
     * Returns the parameter's current value.
     *
     * @return the value
     */
    float getValue();

    /**
     * Returns the parameter's minimum value.
     *
     * @return the minimum value
     */
    float getMinimumValue();

    /**
     * Returns the parameter's maximum value.
     *
     * @return the maximum value
     */
    float getMaximumValue();

    /**
     * Returns the parameter's default value.
     *
     * @return the default value
     */
    float getDefaultValue();

    /** Resets this parameter to its current default value through the normal write path. */
    default void resetToDefault() {
        setValue(getDefaultValue());
    }

    /**
     * Writes the parameter's value through the Editor authoring path when this object belongs to
     * an Editor document, including validation and Undo integration.
     *
     * <p>Prefer this method for single writes — do not reach for an edit session or a command
     * queue. When several writes must land as one Undo unit, wrap them in {@link
     * dev.turboism.sdk.cubism.CubismFacade#authoringTransactions()} instead of calling this method
     * in a loop.
     *
     * @param value the value
     */
    void setValue(float value);

    /**
     * Atomically updates this parameter's Editor authoring definition.
     *
     * <p>Backends that do not expose an Editor-native definition transaction fail
     * explicitly rather than mutating detached runtime metadata.</p>
     * @throws UnsupportedOperationException when the backend does not support parameter definition editing
     * @param definition the definition
     */
    default void updateDefinition(final ParameterDefinition definition) {
        throw new UnsupportedOperationException("Parameter definition editing is unavailable for this backend.");
    }

    /**
     * Atomically updates this parameter's Editor authoring definition together with optional
     * decimal precision and description metadata inside a single Editor Undo unit.
     *
     * <p>Backends that do not expose an Editor-native definition transaction fail explicitly rather
     * than mutating detached runtime metadata.</p>
     *
     * @throws IllegalArgumentException when the definition or metadata is invalid
     * @throws UnsupportedOperationException when the backend does not support definition metadata editing
     * @param definition the definition
     * @param metadata optional precision and description metadata
     */
    default void updateDefinition(final ParameterDefinition definition, final ParameterMetadata metadata) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(metadata, "metadata");
        if (metadata.isEmpty()) {
            updateDefinition(definition);
            return;
        }
        throw new UnsupportedOperationException(
                "Parameter definition metadata editing is unavailable for this backend.");
    }
}
