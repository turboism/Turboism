package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Immutable indexed float sequence. */
@CubismEditor
public interface FloatSequence {

    /**
     * Returns the number of elements.
     *
     * @return the size
     */
    int size();

    /**
     * Returns the element at {@code index}.
     *
     * @param index zero-based position within {@code [0, size())}
     * @return the get
     */
    float get(int index);

    /**
     * Returns whether the sequence contains no elements.
     *
     * @return {@code true} if is empty, otherwise {@code false}
     */
    default boolean isEmpty() {
        return size() == 0;
    }
}
