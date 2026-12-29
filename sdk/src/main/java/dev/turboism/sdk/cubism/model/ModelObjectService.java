package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.model.relations.ModelReferencePage;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceQuery;
import java.util.List;
import java.util.Objects;

/**
 * Typed model-object automation surface shared by plugins, MCP, and other frontends.
 *
 * <p>Implementations use the active Editor authoring model as the write source of truth and fail
 * before mutation when the current host route is unavailable.
 *
 * <p>This service covers structural operations on model objects (rename, reparent, create,
 * delete). It is not the parameter value-write path — use {@link Parameter#setValue(float)},
 * optionally grouped through {@link
 * dev.turboism.sdk.cubism.CubismFacade#authoringTransactions()}.
 */
@CubismEditor
public interface ModelObjectService {

    /**
     * Returns every model object in the active authoring model, in host order.
     *
     * @return the list
     */
    List<ModelObjectDescriptor> list();

    /**
     * Renames one model object.
     *
     * @param target the object to rename
     * @param name the new display name
     * @return the descriptor observed after the rename
     */
    ModelObjectDescriptor rename(ModelObjectReference target, String name);

    /**
     * Moves one model object under {@code parent} at {@code index}.
     *
     * @param target the object to move
     * @param parent the new parent reference
     * @param index position within the new parent's children; negative appends
     * @return the descriptor observed after the move
     */
    ModelObjectDescriptor reparent(ModelObjectReference target, ModelObjectReference parent, int index);

    /**
     * Creates one model object described by {@code request}.
     *
     * @return the descriptor observed after creation
     * @param request the request
     */
    ModelObjectDescriptor create(ModelObjectCreateRequest request);

    /**
     * Deletes one model object under {@code policy}.
     *
     * @param target the object to delete
     * @param policy how contained children are handled
     */
    void delete(ModelObjectReference target, ModelObjectDeletePolicy policy);

    /**
     * Computes a read-only deletion impact preview for {@code request} without mutating the active
     * model or creating an Undo entry.
     *
     * @param request the target object, delete policy, category filter, and pagination bounds
     * @return the structured, paginated deletion impact preview
     */
    @CubismEditor(from = "5.0.00")
    default ModelObjectDeletePreview previewDelete(final ModelObjectDeletePreviewRequest request) {
        Objects.requireNonNull(request, "request");
        throw new ModelObjectOperationException(
                ModelObjectOperationException.Code.UNAVAILABLE, "Model-object delete preview is unavailable");
    }

    /**
     * Queries incoming, outgoing, or bidirectional references for a model object, parameter, or
     * physics group without mutating the active model.
     *
     * @param query the subject node, traversal direction, role filter, and pagination bounds
     * @return the paginated reference edges and role counts
     */
    @CubismEditor(from = "5.0.00")
    default ModelReferencePage queryRelations(final ModelReferenceQuery query) {
        Objects.requireNonNull(query, "query");
        throw new ModelObjectOperationException(
                ModelObjectOperationException.Code.UNAVAILABLE, "Model-object relation queries are unavailable");
    }

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed service whose calls all report {@code UNAVAILABLE}.
     *
     * @return the unavailable
     */
    static ModelObjectService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements ModelObjectService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<ModelObjectDescriptor> list() {
            throw unavailable();
        }

        @Override
        public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(name, "name");
            throw unavailable();
        }

        @Override
        public ModelObjectDescriptor reparent(
                final ModelObjectReference target, final ModelObjectReference parent, final int index) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(parent, "parent");
            throw unavailable();
        }

        @Override
        public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
            Objects.requireNonNull(request, "request");
            throw unavailable();
        }

        @Override
        public void delete(final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(policy, "policy");
            throw unavailable();
        }

        private static ModelObjectOperationException unavailable() {
            return new ModelObjectOperationException(
                    ModelObjectOperationException.Code.UNAVAILABLE, "Model-object automation is unavailable");
        }
    }
}
