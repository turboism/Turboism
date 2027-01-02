package dev.turboism.adapter.cubism.workspace;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.CanvasHintSnapshot;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Reads active canvas overlay hint banners from the focused Cubism document views. */
final class CanvasHintReader {
    private static final String HINT_ENTITY_CLASS = "com.live2d.cubism.view.context.HintEntity";
    private static final String METHOD_VIEW_CONTEXTS = "getViewContexts";
    private static final String METHOD_SCENE_GRAPH = "getSceneGraph";
    private static final String METHOD_OBJECTS_ON_COMPONENT = "getObjectsOnComponent";
    private static final String METHOD_CHILDREN = "getChildren";
    private static final String METHOD_ENABLED = "getEnabled";
    private static final String METHOD_TEXT = "getText";
    private static final String METHOD_HINT_KEY = "getHintKey";
    private static final String METHOD_FUNC = "getFunc";

    private CanvasHintReader() {}

    static List<CanvasHintSnapshot> read(final VerifiedMemberResolver resolver) {
        final Object controller = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                resolver, GeneratedProjectWorkspaceCallSites::instance);
        if (controller == null) return List.of();
        final Object activeDocument = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller);
        if (activeDocument == null) return List.of();
        return readFromDocument(activeDocument);
    }

    static List<CanvasHintSnapshot> readFromDocument(final Object document) {
        if (document == null) return List.of();
        final Object rawViews = invokeOrNull(document, METHOD_VIEW_CONTEXTS);
        if (!(rawViews instanceof Iterable<?> views)) return List.of();
        final Set<CanvasHintSnapshot> collected = new LinkedHashSet<>();
        for (Object view : views) {
            if (view == null) continue;
            final Object sceneGraph = invokeOrNull(view, METHOD_SCENE_GRAPH);
            if (sceneGraph == null) continue;
            final Object overlayRoot = invokeOrNull(sceneGraph, METHOD_OBJECTS_ON_COMPONENT);
            if (overlayRoot == null) continue;
            final Object rawChildren = invokeOrNull(overlayRoot, METHOD_CHILDREN);
            if (!(rawChildren instanceof Iterable<?> children)) continue;
            for (Object entity : children) {
                if (entity == null
                        || !HINT_ENTITY_CLASS.equals(entity.getClass().getName())) continue;
                if (!Boolean.TRUE.equals(invokeOrNull(entity, METHOD_ENABLED))) continue;
                final Object rawText = invokeOrNull(entity, METHOD_TEXT);
                if (!(rawText instanceof String text) || text.isBlank()) continue;
                final Object rawKey = invokeOrNull(entity, METHOD_HINT_KEY);
                final Optional<String> key = rawKey == null ? Optional.empty() : Optional.of(rawKey.toString());
                final boolean clickable = invokeOrNull(entity, METHOD_FUNC) != null;
                collected.add(new CanvasHintSnapshot(text, key, clickable));
            }
        }
        return List.copyOf(collected);
    }

    private static Object invokeOrNull(final Object target, final String methodName) {
        try {
            return HostHandleBinder.invokeMethod(MethodHandleCache.method(target.getClass(), methodName), target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }
}
