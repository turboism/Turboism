package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

/** Cubism updates both layer ownership and its GUID index through the root group. */
record EditorImageLayers(MethodHandle root, MethodHandle add) {
    private static final String BINDING_TABLE = "editor-image-layers";
    private static final String CHILDREN = "cubism.editor-model.layered-image.children";
    private static final String FAILURE = "Cubism did not retain the image layer";
    private static final int SINGLE = 1;
    private static final int FIRST = 0;
    private static final int APPEND = -1;

    static EditorImageLayers bind(VerifiedMemberResolver resolver) {
        if (!resolver.hasAlias(CHILDREN)) return null;
        try {
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(BINDING_TABLE, resolver.hostClassLoader());
            return new EditorImageLayers(
                    binder.virtual("getRootLayer", MethodType.methodType(Object.class, Object.class)),
                    binder.virtual(
                            "addChild", MethodType.methodType(void.class, Object.class, Object.class, int.class)));
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    void append(VerifiedMemberResolver resolver, Object owner, Object page) {
        EditorTextureAccessSupport.withHandles(resolver, handles -> {
            append(handles, owner, page);
            return null;
        });
    }

    void append(GeneratedEditorTextureCallSites handles, Object owner, Object page) {
        final var layers = (List<?>) handles.layeredImageChildren().invoke(page);
        if (layers.size() != SINGLE) throw new IllegalStateException(FAILURE);
        final Object child = layers.get(FIRST);
        try {
            final Object parent = root.invokeExact(owner);
            add.invokeExact(parent, child, APPEND);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException(FAILURE, failure);
        }
        if (!((List<?>) handles.layeredImageChildren().invoke(owner)).contains(child))
            throw new IllegalStateException(FAILURE);
    }
}
