package dev.turboism.adapter.cubism.editor.object;

/** Seam for SDK object views to expose their generation-bound native source. */
public interface EditorNativeObjectRef {

    /**
     * Returns the verified native host source object backing this SDK view.
     *
     * @return native source result
     */
    public Object nativeSource();
}
