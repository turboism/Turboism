package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed operations of the parameter-structure family of the editing surface: reading the
 * parameter tree and adding, editing, deleting, or reordering parameters and parameter groups.
 */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public interface ParameterStructureOps {

    /**
     * Reads the whole parameter tree ({@code GetParameterStructure}).
     *
     * @return the root parameter group; parameters outside any group appear as its children
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    EditParameterGroupNode parameterStructure() throws EditSessionException;

    /**
     * Adds a parameter ({@code AddParameter}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean addParameter(AddParameter request) throws EditSessionException;

    /**
     * Adds a parameter group ({@code AddParameterGroup}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean addParameterGroup(AddParameterGroup request) throws EditSessionException;

    /**
     * Edits one parameter ({@code EditParameter}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean editParameter(EditParameter request) throws EditSessionException;

    /**
     * Edits one parameter group ({@code EditParameterGroup}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean editParameterGroup(EditParameterGroup request) throws EditSessionException;

    /**
     * Deletes one parameter ({@code DeleteParameter}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean deleteParameter(DeleteParameter request) throws EditSessionException;

    /**
     * Deletes one parameter group ({@code DeleteParameterGroup}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean deleteParameterGroup(DeleteParameterGroup request) throws EditSessionException;

    /**
     * Moves a parameter into a group ({@code MoveParameter}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean moveParameter(MoveParameter request) throws EditSessionException;

    /**
     * Reorders a parameter group among its siblings ({@code MoveParameterGroup}); returns
     * {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean moveParameterGroup(MoveParameterGroup request) throws EditSessionException;

    /**
     * Returns a fail-closed implementation in which every operation is unavailable.
     *
     * @return the unavailable
     */
    static ParameterStructureOps unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements ParameterStructureOps {
        /** Instance option. */
        INSTANCE;

        @Override
        public EditParameterGroupNode parameterStructure() throws EditSessionException {
            throw new EditUnavailableException("ParameterStructureOps.parameterStructure");
        }

        @Override
        public boolean addParameter(final AddParameter request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.addParameter");
        }

        @Override
        public boolean addParameterGroup(final AddParameterGroup request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.addParameterGroup");
        }

        @Override
        public boolean editParameter(final EditParameter request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.editParameter");
        }

        @Override
        public boolean editParameterGroup(final EditParameterGroup request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.editParameterGroup");
        }

        @Override
        public boolean deleteParameter(final DeleteParameter request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.deleteParameter");
        }

        @Override
        public boolean deleteParameterGroup(final DeleteParameterGroup request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.deleteParameterGroup");
        }

        @Override
        public boolean moveParameter(final MoveParameter request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.moveParameter");
        }

        @Override
        public boolean moveParameterGroup(final MoveParameterGroup request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("ParameterStructureOps.moveParameterGroup");
        }
    }

    /**
     * {@code AddParameter} request. All fields are optional; absent fields take editor defaults.
     * {@code group} places the parameter inside an existing group.
     *
     * @param name the name
     * @param id the ID
     * @param group the group
     * @param min the min
     * @param defaultValue the default value
     * @param max the max
     * @param blendShape the blend shape
     */
    record AddParameter(
            Optional<String> name,
            Optional<ParameterId> id,
            Optional<ParameterGroupId> group,
            Optional<Double> min,
            Optional<Double> defaultValue,
            Optional<Double> max,
            boolean blendShape) {

        /**
         * Creates a new {@code AddParameter} instance.
         *
         * @param name the name
         * @param id the ID
         * @param group the group
         * @param min the min
         * @param defaultValue the default value
         * @param max the max
         * @param blendShape the blend shape
         */
        public AddParameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(group, "group");
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(defaultValue, "defaultValue");
            Objects.requireNonNull(max, "max");
            requireFinite(min, "min");
            requireFinite(defaultValue, "defaultValue");
            requireFinite(max, "max");
        }

        private static void requireFinite(final Optional<Double> value, final String field) {
            value.ifPresent(v -> {
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException(field + " must be finite");
                }
            });
        }
    }

    /**
     * {@code AddParameterGroup} request; absent fields take editor defaults.
     *
     * @param name the name
     * @param id the ID
     */
    record AddParameterGroup(Optional<String> name, Optional<ParameterGroupId> id) {
        /**
         * Creates a new {@code AddParameterGroup} instance.
         *
         * @param name the name
         * @param id the ID
         */
        public AddParameterGroup {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * {@code EditParameter} request: {@code id} selects the parameter; the remaining fields are
     * applied only when present. {@code newId} renames the identifier.
     *
     * @param id the ID
     * @param newId the new ID
     * @param name the name
     * @param min the min
     * @param defaultValue the default value
     * @param max the max
     * @param repeat the repeat
     */
    record EditParameter(
            ParameterId id,
            Optional<ParameterId> newId,
            Optional<String> name,
            Optional<Double> min,
            Optional<Double> defaultValue,
            Optional<Double> max,
            Optional<Boolean> repeat) {

        /**
         * Creates a new {@code EditParameter} instance.
         *
         * @param id the ID
         * @param newId the new ID
         * @param name the name
         * @param min the min
         * @param defaultValue the default value
         * @param max the max
         * @param repeat the repeat
         */
        public EditParameter {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(newId, "newId");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(defaultValue, "defaultValue");
            Objects.requireNonNull(max, "max");
            Objects.requireNonNull(repeat, "repeat");
        }
    }

    /**
     * {@code EditParameterGroup} request: {@code id} selects the group; the rest apply when present.
     *
     * @param id the ID
     * @param newId the new ID
     * @param name the name
     * @param labelColor the label color
     */
    record EditParameterGroup(
            ParameterGroupId id,
            Optional<ParameterGroupId> newId,
            Optional<String> name,
            Optional<EditLabelColor> labelColor) {

        /**
         * Creates a new {@code EditParameterGroup} instance.
         *
         * @param id the ID
         * @param newId the new ID
         * @param name the name
         * @param labelColor the label color
         */
        public EditParameterGroup {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(newId, "newId");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(labelColor, "labelColor");
        }
    }

    /**
     * {@code DeleteParameter} request.
     *
     * @param id the ID
     */
    record DeleteParameter(ParameterId id) {
        /**
         * Creates a new {@code DeleteParameter} instance.
         *
         * @param id the ID
         */
        public DeleteParameter {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * {@code DeleteParameterGroup} request.
     *
     * @param id the ID
     */
    record DeleteParameterGroup(ParameterGroupId id) {
        /**
         * Creates a new {@code DeleteParameterGroup} instance.
         *
         * @param id the ID
         */
        public DeleteParameterGroup {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * {@code MoveParameter} request: moves {@code id} into {@code group}, optionally at an
     * explicit child index.
     *
     * @param id the ID
     * @param group the group
     * @param insertIndex the insert index
     */
    record MoveParameter(ParameterId id, ParameterGroupId group, Optional<Integer> insertIndex) {
        /**
         * Creates a new {@code MoveParameter} instance.
         *
         * @param id the ID
         * @param group the group
         * @param insertIndex the insert index
         */
        public MoveParameter {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(group, "group");
            Objects.requireNonNull(insertIndex, "insertIndex");
            insertIndex.ifPresent(i -> {
                if (i < 0) {
                    throw new IllegalArgumentException("insertIndex must be non-negative");
                }
            });
        }
    }

    /**
     * {@code MoveParameterGroup} request: reorders {@code id} to {@code insertIndex}.
     *
     * @param id the ID
     * @param insertIndex the insert index
     */
    record MoveParameterGroup(ParameterGroupId id, int insertIndex) {
        /**
         * Creates a new {@code MoveParameterGroup} instance.
         *
         * @param id the ID
         * @param insertIndex the insert index
         */
        public MoveParameterGroup {
            Objects.requireNonNull(id, "id");
            if (insertIndex < 0) {
                throw new IllegalArgumentException("insertIndex must be non-negative");
            }
        }
    }
}
