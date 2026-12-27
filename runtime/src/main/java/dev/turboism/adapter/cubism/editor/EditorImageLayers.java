package dev.turboism.adapter.cubism.editor;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

/** Cubism updates both layer ownership and its GUID index through the root group. */
record EditorImageLayers(MethodHandle root, MethodHandle add) {
    private static final String IMAGE = "cubism.editor-model.layered-image.class";
    private static final String GROUP = "cubism.editor-model.layer-group.class";
    private static final String ENTRY = "cubism.editor-model.layer-entry.class";
    private static final String CHILDREN = "cubism.editor-model.layered-image.children";
    private static final String ROOT = "getRootLayer";
    private static final String ADD = "addChild";
    private static final String FAILURE = "Cubism did not retain the image layer";
    private static final int SINGLE = 1;
    private static final int FIRST = 0;
    private static final int APPEND = -1;

    static EditorImageLayers bind(VerifiedMemberResolver resolver) {
        if (!resolver.hasAlias(CHILDREN) || !resolver.hasAlias(GROUP) || !resolver.hasAlias(ENTRY)) return null;
        try {
            final var loader = resolver.hostClassLoader();
            final var image = Class.forName(
                    HostHandles.toBinaryName(resolver.verifiedSelector(IMAGE).ownerInternalName()), false, loader);
            final var group = Class.forName(
                    HostHandles.toBinaryName(resolver.verifiedSelector(GROUP).ownerInternalName()), false, loader);
            final var entry = Class.forName(
                    HostHandles.toBinaryName(resolver.verifiedSelector(ENTRY).ownerInternalName()), false, loader);
            final var root = ReflectAccess.publicMethod(image, ROOT);
            final var add = ReflectAccess.publicMethod(root.getReturnType(), ADD, entry, int.class);
            if (!group.isAssignableFrom(root.getReturnType()) || add.getReturnType() != void.class) return null;
            return new EditorImageLayers(
                    HostHandles.virtual(root, MethodType.methodType(Object.class, Object.class)),
                    HostHandles.virtual(add, MethodType.methodType(void.class, Object.class, Object.class, int.class)));
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    void append(VerifiedMemberResolver resolver, Object owner, Object page) {
        final var layers = (List<?>) resolver.invoke(CHILDREN, page);
        if (layers.size() != SINGLE) throw new IllegalStateException(FAILURE);
        final Object child = layers.get(FIRST);
        try {
            final Object parent = root.invokeExact(owner);
            add.invokeExact(parent, child, APPEND);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException(FAILURE, failure);
        }
        if (!((List<?>) resolver.invoke(CHILDREN, owner)).contains(child)) throw new IllegalStateException(FAILURE);
    }
}
