package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Package-private stateless helpers shared across the Cubism Editor texture access classes.
 */
final class EditorTextureAccessSupport {

    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";

    private EditorTextureAccessSupport() {}

    static void vetoOrThrow(
            final TextureAtlasLifecycleEvents lifecycleEvents,
            final TextureAtlasLifecycleEvent.Operation operation,
            final String label) {
        if (lifecycleEvents == null) {
            return;
        }
        final Optional<String> vetoReason = lifecycleEvents.veto(operation, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    static <T> T runVetoedLifecycle(
            final TextureAtlasLifecycleEvents lifecycleEvents,
            final TextureAtlasLifecycleEvent.Operation operation,
            final String label,
            final Supplier<T> action) {
        vetoOrThrow(lifecycleEvents, operation, label);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.before(operation, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final T result = action.get();
                        if (lifecycleEvents != null) {
                            lifecycleEvents.on(operation);
                        }
                        succeeded = true;
                        return result;
                    } finally {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.after(operation, succeeded, Optional.empty());
                        }
                    }
                },
                ignored -> true);
    }

    static void registerAppliedUndo(final EditorTextureCallSites callSites, final Object edit, final Object undoable) {
        try {
            final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
            if (!Boolean.TRUE.equals(accepted)) {
                throw new IllegalStateException("Cubism rejected the texture Undo entry.");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: nested revert runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            try {
                callSites.textureUndoUndo().invoke(undoable);
            } catch (RuntimeException | Error compensation) {
                // @containment-exempt: compensation failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, compensation);
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites callSites,
            final Object undoable,
            final Object source,
            final Object app) {
        attachFullRefreshListener(resolver, callSites, undoable, source, app, null);
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites callSites,
            final Object undoable,
            final Object source,
            final Object app,
            final Object modelImageToReset) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            if (modelImageToReset != null) {
                callSites.modelImageReset().invoke(modelImageToReset);
            }
            callSites.modelSourceUpdateInstances().invoke(source);
            final Object completePack = callSites.appControllerCompletePack().invoke(app);
            callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
            callSites.completePackUpdateProject().invoke(completePack);
            callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            return null;
        });
        callSites.undoAddListener().invoke(undoable, listener);
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final Object undoable,
            final Object source,
            final Object app,
            final Object modelImageToReset) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            EditorTextureCallSites.withHandles(resolver, callSites -> {
                if (modelImageToReset != null) {
                    callSites.modelImageReset().invoke(modelImageToReset);
                }
                callSites.modelSourceUpdateInstances().invoke(source);
                final Object completePack =
                        callSites.appControllerCompletePack().invoke(app);
                callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
                callSites.completePackUpdateProject().invoke(completePack);
                callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                return null;
            });
            return null;
        });
        EditorTextureCallSites.withHandles(resolver, callSites -> {
            callSites.undoAddListener().invoke(undoable, listener);
            return null;
        });
    }

    static Object textureManager(final EditorTextureCallSites callSites, final Object source) {
        final Object manager = callSites.modelSourceTextureManager().invoke(source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    static Object textureManager(final VerifiedMemberResolver resolver, final Object source) {
        return EditorTextureCallSites.withHandles(resolver, callSites -> textureManager(callSites, source));
    }

    static Object handler(final EditorTextureCallSites callSites, final Object source) {
        final Object handler = callSites.textureManagerHandler().invoke(textureManager(callSites, source));
        if (handler == null) {
            throw new IllegalStateException("Editor texture handler is unavailable.");
        }
        return handler;
    }

    static List<?> list(
            final EditorTextureCallSites callSites, final String alias, final Object target, final String label) {
        final Object raw = callSites.methodByAlias(alias).invoke(target);
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        return values;
    }

    static List<?> list(final Object value, final String label) {
        if (value == null || !(value instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        final List<Object> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    static String guidValue(final EditorTextureCallSites callSites, final Object guid, final String label) {
        final Object raw = callSites.guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    static String guidValue(final VerifiedMemberResolver resolver, final Object guid, final String label) {
        if (guid == null) {
            throw new IllegalStateException("Editor " + label + " GUID is unavailable.");
        }
        return EditorTextureCallSites.withHandles(resolver, callSites -> guidValue(callSites, guid, label));
    }

    static int dimension(
            final EditorTextureCallSites callSites, final Object image, final String alias, final String label) {
        final Object raw = callSites.methodByAlias(alias).invoke(image);
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException("Editor " + label + " dimension is invalid.");
        }
        return value;
    }

    static int dimension(final Object value, final String label) {
        if (!(value instanceof Integer number) || number < 0) {
            throw new IllegalStateException("Editor " + label + " is invalid.");
        }
        return number;
    }

    static Object findModelImage(final EditorTextureCallSites callSites, final Object source, final ModelImageId id) {
        for (final Object image : list(
                callSites,
                "cubism.editor-model.texture-manager.all-model-images",
                textureManager(callSites, source),
                "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (guidValue(callSites, guid, "model image").equals(id.value())) {
                return image;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    static Object findModelImage(final VerifiedMemberResolver resolver, final Object manager, final ModelImageId id) {
        return EditorTextureCallSites.withHandles(resolver, callSites -> {
            for (final Object image :
                    list(callSites.textureManagerAllModelImages().invoke(manager), "model image")) {
                if (!callSites.modelImageClass().isInstance(image)) {
                    throw new IllegalStateException("model image has an invalid verified host type.");
                }
                final Object guid = callSites.modelImageGuid().invoke(image);
                if (id.value().equals(guidValue(resolver, guid, "model image"))) {
                    return image;
                }
            }
            throw new NoSuchElementException("Cubism model image is absent: " + id.value());
        });
    }

    static Object findModelImageGuid(
            final EditorTextureCallSites callSites, final Object source, final ModelImageId id) {
        for (final Object image : list(
                callSites,
                "cubism.editor-model.texture-manager.all-model-images",
                textureManager(callSites, source),
                "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (guidValue(callSites, guid, "model image").equals(id.value())) {
                return guid;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    record SimpleModelImageEntry(ModelImageId id, String name, int width, int height, String memo)
            implements ModelImageEntry {}
}
