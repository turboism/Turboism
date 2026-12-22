package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import java.util.List;

/**
 * One Cubism ArtPath model object (Wave 2 fail-closed interface).
 *
 * <p>Operations remain unavailable until verified cross-version bytecode selector records are
 * present for the running Cubism Editor host.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ArtPath {

    /** Returns this ArtPath's stable identity within the model. */
    ModelObjectId id();

    /** Returns this ArtPath's display name, or its ID text when unavailable. */
    default String name() {
        return id().value();
    }

    /** Renames this ArtPath inside the native Undo envelope. */
    default void setName(final String name) {
        throw unavailable("ArtPath name editing");
    }

    /** Returns whether this ArtPath is visible. */
    default boolean visible() {
        throw unavailable("ArtPath visibility");
    }

    /** Changes this ArtPath's visibility inside the native Undo envelope. */
    default void setVisible(final boolean visible) {
        throw unavailable("ArtPath visibility editing");
    }

    /** Returns this ArtPath's opacity in {@code [0,1]}. */
    default float opacity() {
        throw unavailable("ArtPath opacity");
    }

    /** Changes this ArtPath's opacity in {@code [0,1]} inside the native Undo envelope. */
    default void setOpacity(final float opacity) {
        throw unavailable("ArtPath opacity editing");
    }

    /** Returns this ArtPath's control points in canvas coordinates. */
    default List<Point2> controlPoints() {
        throw unavailable("ArtPath control points");
    }

    /** Replaces this ArtPath's control points inside the native Undo envelope. */
    default void setControlPoints(final List<Point2> points) {
        throw unavailable("ArtPath control-point editing");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
