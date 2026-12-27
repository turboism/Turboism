package dev.turboism.adapter.cubism.editor;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

/** Cubism updates both layer ownership and its GUID index through the root group. */
record EditorImageLayers(MethodHandle root, MethodHandle add, boolean useResolverAliases) {
    private static final String BINDING_TABLE = "editor-image-layers";
    private static final String CHILDREN = "cubism.editor-model.layered-image.children";
    private static final String ROOT_LAYER = "cubism.editor-model.layered-image.root-layer";
    private static final String ADD_CHILD = "cubism.editor-model.layer-group.add-child";
    private static final String FAILURE = "Cubism did not retain the image layer";
    private static final int SINGLE = 1;
    private static final int FIRST = 0;
    private static final int APPEND = -1;

    static EditorImageLayers bind(VerifiedMemberResolver resolver) {
        if (!resolver.hasAlias(CHILDREN)) return null;
        if (resolver.hasAlias(ROOT_LAYER) && resolver.hasAlias(ADD_CHILD)) {
            return new EditorImageLayers(null, null, true);
        }
        try {
            final HostHandleBinder binder = HostHandleBinder.forLoader(BINDING_TABLE, resolver.hostClassLoader());
            return new EditorImageLayers(
                    binder.virtual("getRootLayer", MethodType.methodType(Object.class, Object.class)),
                    binder.virtual(
                            "addChild", MethodType.methodType(void.class, Object.class, Object.class, int.class)),
                    false);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    void append(VerifiedMemberResolver resolver, Object owner, Object page) {
        final var layers = (List<?>) resolver.invoke(CHILDREN, page);
        if (layers.size() != SINGLE) throw new IllegalStateException(FAILURE);
        final Object child = layers.get(FIRST);
        try {
            if (useResolverAliases) {
                final Object parent = resolver.invoke(ROOT_LAYER, owner);
                resolver.invoke(ADD_CHILD, parent, child, APPEND);
            } else {
                final Object parent = root.invokeExact(owner);
                add.invokeExact(parent, child, APPEND);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException(FAILURE, failure);
        }
        if (!((List<?>) resolver.invoke(CHILDREN, owner)).contains(child)) throw new IllegalStateException(FAILURE);
    }
}
