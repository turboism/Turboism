package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Parameters in one Cubism model.
 *
 * <p>Value writes go through {@link Parameter#setValue(float)} on the objects returned here.
 * Structural operations — {@link #create}, {@link #copy}, {@link #remove}, {@link #createMany} —
 * are Editor authoring writes and join an ambient authoring transaction when one is open.
 */
@CubismEditor
public interface Parameters {

    /**
     * Returns all parameters in stable model order.
     *
     * @return the all
     */
    List<Parameter> all();

    /**
     * Finds one parameter by ID.
     *
     * @throws NoSuchElementException when the ID is absent
     * @param id the ID
     * @return the find
     */
    Parameter find(ParameterId id);

    /**
     * Returns the parameter with the exact ID, or empty when it is absent.
     *
     * @param id the ID
     * @return an optional find by ID
     */
    default Optional<Parameter> findById(final ParameterId id) {
        Objects.requireNonNull(id, "id");
        return all().stream().filter(parameter -> parameter.id().equals(id)).findFirst();
    }

    /**
     * Convenience overload for an exact parameter ID string.
     *
     * @param id the ID
     * @return an optional find by ID
     */
    default Optional<Parameter> findById(final String id) {
        return findById(new ParameterId(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns parameters whose available user-facing name exactly equals {@code name}.
     * Duplicate names are preserved in stable model order.
     *
     * @param name the name
     * @return the find by name
     */
    default List<Parameter> findByName(final String name) {
        Objects.requireNonNull(name, "name");
        return filter(parameter -> parameter.name().filter(name::equals).isPresent());
    }

    /**
     * Searches IDs and available user-facing names using a case-insensitive contains match.
     * Results preserve stable model order.
     *
     * @param text the text
     * @return the search
     */
    default List<Parameter> search(final String text) {
        Objects.requireNonNull(text, "text");
        final String query = text.toLowerCase(Locale.ROOT);
        return filter(parameter ->
                parameter.id().value().toLowerCase(Locale.ROOT).contains(query)
                        || parameter
                                .name()
                                .map(value -> value.toLowerCase(Locale.ROOT).contains(query))
                                .orElse(false));
    }

    /**
     * Applies a developer-defined filter and returns an immutable stable-order result.
     *
     * @param predicate the predicate
     * @return the filter
     */
    default List<Parameter> filter(final Predicate<Parameter> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return all().stream().filter(predicate).toList();
    }

    /**
     * Creates a new parameter in the root parameter folder and returns it.
     *
     * <p>The write is undoable and generation-bound. The definition ID must be
     * unique in the active model.</p>
     *
     * @throws IllegalArgumentException when the ID is already present or the definition is invalid
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param definition the definition
     * @return the resulting {@code Parameter}
     */
    default Parameter create(final ParameterDefinition definition) {
        return create(definition, java.util.Optional.empty());
    }

    /**
     * Creates a new parameter in the requested parameter folder and returns it.
     *
     * @throws IllegalArgumentException when the ID is already present or the definition is invalid
     * @throws NoSuchElementException when the folder is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param definition the definition
     * @param folderId the folder ID
     * @return the resulting {@code Parameter}
     */
    default Parameter create(
            final ParameterDefinition definition,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(folderId, "folderId");
        throw new UnsupportedOperationException("Parameter creation is unavailable.");
    }

    /**
     * Creates a new parameter in the root parameter folder with optional precision and description
     * metadata and returns it.
     *
     * <p>The definition and metadata are applied inside a single Editor Undo unit.</p>
     *
     * @throws IllegalArgumentException when the ID is already present or the definition/metadata is invalid
     * @throws UnsupportedOperationException when the backend does not support parameter authoring with metadata
     * @param definition the definition
     * @param metadata optional precision and description metadata
     * @return the resulting {@code Parameter}
     */
    default Parameter create(final ParameterDefinition definition, final ParameterMetadata metadata) {
        return create(definition, java.util.Optional.empty(), metadata);
    }

    /**
     * Creates a new parameter in the requested parameter folder with optional precision and
     * description metadata and returns it.
     *
     * <p>The definition and metadata are applied inside a single Editor Undo unit.</p>
     *
     * @throws IllegalArgumentException when the ID is already present or the definition/metadata is invalid
     * @throws NoSuchElementException when the folder is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring with metadata
     * @param definition the definition
     * @param folderId the folder ID
     * @param metadata optional precision and description metadata
     * @return the resulting {@code Parameter}
     */
    default Parameter create(
            final ParameterDefinition definition,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId,
            final ParameterMetadata metadata) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(folderId, "folderId");
        Objects.requireNonNull(metadata, "metadata");
        if (metadata.isEmpty()) {
            return create(definition, folderId);
        }
        throw new UnsupportedOperationException("Parameter creation with metadata is unavailable.");
    }

    /**
     * Duplicates one parameter next to the source parameter and returns the copy.
     *
     * <p>The copy receives a fresh unique ID and copies the definition fields of
     * the source.</p>
     *
     * @throws NoSuchElementException when the source parameter is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param id the ID
     * @return the copy
     */
    default Parameter copy(final ParameterId id) {
        Objects.requireNonNull(id, "id");
        throw new UnsupportedOperationException("Parameter duplication is unavailable.");
    }

    /**
     * Deletes one parameter, including its keyform bindings, Morph Targets, and physics references.
     *
     * @throws NoSuchElementException when the parameter is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param id the ID
     */
    default void remove(final ParameterId id) {
        Objects.requireNonNull(id, "id");
        throw new UnsupportedOperationException("Parameter deletion is unavailable.");
    }

    /**
     * Creates several parameters in the root parameter folder as one undo unit and returns them.
     *
     * <p>The whole batch shares a single Undo entry: either every definition is
     * applied or (on failure) the envelope is rolled back.</p>
     *
     * @throws IllegalArgumentException when an ID is already present, duplicated within
     *                                  the batch, or a definition is invalid
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param definitions the definitions
     * @return the create many
     */
    default List<Parameter> createMany(final List<ParameterDefinition> definitions) {
        return createMany(definitions, java.util.Optional.empty());
    }

    /**
     * Creates several parameters in the requested parameter folder as one undo unit and returns them.
     *
     * @throws IllegalArgumentException when an ID is already present, duplicated within
     *                                  the batch, or a definition is invalid
     * @throws NoSuchElementException   when the folder is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param definitions the definitions
     * @param folderId the folder ID
     * @return the create many
     */
    default List<Parameter> createMany(
            final List<ParameterDefinition> definitions,
            final java.util.Optional<dev.turboism.sdk.cubism.id.ParameterGroupId> folderId) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(folderId, "folderId");
        throw new UnsupportedOperationException("Batch parameter creation is unavailable.");
    }

    /**
     * Deletes several parameters as one undo unit.
     *
     * @throws NoSuchElementException when any parameter is absent
     * @throws UnsupportedOperationException when the backend does not support parameter authoring
     * @param ids the IDs
     */
    default void removeMany(final List<ParameterId> ids) {
        Objects.requireNonNull(ids, "ids");
        throw new UnsupportedOperationException("Batch parameter deletion is unavailable.");
    }

    /**
     * Applies a batch of transient parameter values for live model evaluation and viewport
     * rendering without creating an Editor Undo entry or marking the document dirty.
     *
     * <p>Each value is clamped to its parameter's declared {@code [minimum, maximum]} range.
     * When {@code values} is empty, an authorized backend performs no host mutation.</p>
     *
     * @param values parameter values keyed by {@link ParameterId}
     * @throws IllegalArgumentException when any value is non-finite
     * @throws NoSuchElementException when any parameter ID is absent
     * @throws UnsupportedOperationException when the backend does not support transient parameter evaluation
     */
    @CubismEditor(from = "5.0.00")
    default void applyTransientValues(final Map<ParameterId, Float> values) {
        Objects.requireNonNull(values, "values");
        throw new UnsupportedOperationException("Transient parameter evaluation is unavailable.");
    }
}
