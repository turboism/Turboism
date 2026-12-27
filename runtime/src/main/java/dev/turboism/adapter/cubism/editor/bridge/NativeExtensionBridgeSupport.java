package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_ALL_DEFORMERS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_APP_INSTANCE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_CURRENT_DOCUMENT;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_DEFORMER_SOURCE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_EXTENSIONS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_GUID_VALUE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_HANDLER;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_ID_VALUE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_KEYFORM_UNDO;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_MODELING_DOCUMENT_CLASS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_MODELING_EDIT_MODE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_MODELING_LAST_ACTIVE_VIEW;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAMETER_CLASS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAMETER_ID;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAMETER_SET;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAMETER_SOURCE;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_PARAM_GUID;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_SOURCE_ID;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD_LISTENER;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD_REMOVE_EXTENSION;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_LISTENER_CLASS;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UPDATE_INSTANCES;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_VIEW_COMPLETE_PACK;
import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_WARP_SOURCE_CLASS;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Shared package-private helpers for native Cubism extension bridges ({@link NativeAutoYureBridge},
 * {@link NativeRotate3DBridge}, and {@link NativeAutoFaceBridge}), consolidating native Undo
 * admission, extension lookup, modeling context resolution, parameter/deformer lookup, model
 * refresh, and identifier extraction.
 */
final class NativeExtensionBridgeSupport {

    private NativeExtensionBridgeSupport() {}

    static void admitKeyformUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource,
            final String unavailableMessage) {
        final Object handler = resolver.invoke(ALIAS_HANDLER, targetSource);
        if (handler == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        final Object keyformUndo = resolver.invoke(ALIAS_KEYFORM_UNDO, handler, transactionLabel);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, keyformUndo, Boolean.TRUE), transactionLabel);
    }

    static void admitExtensionUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object targetSource,
            final Object extension,
            final int index,
            final boolean isAdd,
            final Runnable onUndoReplay) {
        final Object undo = resolver.construct(
                ALIAS_UNDO_ADD_REMOVE_EXTENSION,
                targetSource,
                extension,
                Integer.valueOf(index),
                Boolean.valueOf(isAdd));
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), transactionLabel);
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            onUndoReplay.run();
            return null;
        });
        resolver.invoke(ALIAS_UNDO_ADD_LISTENER, undo, listener);
    }

    static ExtensionMatch findExtension(
            final VerifiedMemberResolver resolver, final Object source, final String extensionClassAlias) {
        final Object rawExtensions = resolver.invoke(ALIAS_EXTENSIONS, source);
        if (!(rawExtensions instanceof List<?> extensions)) {
            return null;
        }
        for (int i = 0; i < extensions.size(); i++) {
            final Object extension = extensions.get(i);
            if (extension != null && resolver.isInstance(extensionClassAlias, extension)) {
                return new ExtensionMatch(extension, i);
            }
        }
        return null;
    }

    static void refreshModel(final VerifiedMemberResolver resolver, final Object modelSource) {
        resolver.invoke(ALIAS_UPDATE_INSTANCES, modelSource);
    }

    static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_ID_VALUE, idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_GUID_VALUE, guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static ModelingContext resolveModelingContext(
            final VerifiedMemberResolver resolver, final String unavailableMessage) {
        final Object document = resolveModelingDocument(resolver);
        final Object editMode = resolver.invoke(ALIAS_MODELING_EDIT_MODE, document);
        final Object view = resolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, document);
        final Object completePack = view == null ? null : resolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        if (editMode == null || completePack == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        return new ModelingContext(completePack, editMode);
    }

    static Object resolveCompletePack(final VerifiedMemberResolver resolver, final String unavailableMessage) {
        final Object document = resolveModelingDocument(resolver);
        final Object view = resolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, document);
        final Object completePack = view == null ? null : resolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        if (completePack == null) {
            throw new IllegalStateException(unavailableMessage);
        }
        return completePack;
    }

    static Object resolveParameter(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final List<?> parameters = readParametersOrNull(resolver, model);
        if (parameters == null) {
            throw new IllegalStateException("Editor model parameter list is unavailable.");
        }
        for (final Object parameter : parameters) {
            if (parameter == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, parameter)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PARAMETER_ID, parameter));
            if (parameterId.value().equals(id)) {
                return parameter;
            }
        }
        throw new NoSuchElementException("Parameter not found: " + parameterId.value());
    }

    static ParameterTarget resolveParameterTarget(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final Object parameter = resolveParameter(resolver, model, parameterId);
        final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
        if (source == null) {
            throw new IllegalStateException("Editor parameter source is unavailable for: " + parameterId.value());
        }
        final Object guid = resolver.invoke(ALIAS_PARAM_GUID, source);
        final String guidValue = guidValue(resolver, guid);
        if (guidValue == null) {
            throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
        }
        return new ParameterTarget(parameter, source, guid, guidValue);
    }

    static Object resolveParameterGuid(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final Object parameter = resolveParameter(resolver, model, parameterId);
        final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
        final Object guid = source == null ? null : resolver.invoke(ALIAS_PARAM_GUID, source);
        if (guid == null) {
            throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
        }
        return guid;
    }

    static Map<String, ParameterId> indexParametersByGuid(final VerifiedMemberResolver resolver, final Object model) {
        final Map<String, ParameterId> map = new HashMap<>();
        final List<?> parameters = readParametersOrNull(resolver, model);
        if (parameters == null) {
            return map;
        }
        for (final Object parameter : parameters) {
            if (parameter == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, parameter)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PARAMETER_ID, parameter));
            final Object source = resolver.invoke(ALIAS_PARAMETER_SOURCE, parameter);
            final String guid = source == null ? null : guidValue(resolver, resolver.invoke(ALIAS_PARAM_GUID, source));
            if (id != null && guid != null) {
                map.put(guid, new ParameterId(id));
            }
        }
        return map;
    }

    static WarpDeformerMatch resolveWarpDeformer(
            final VerifiedMemberResolver resolver,
            final Object model,
            final DeformerId deformerId,
            final String requiredDeformerClassAlias,
            final String notWarpMessage) {
        final Object rawDeformers = resolver.invoke(ALIAS_ALL_DEFORMERS, model);
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = resolver.invoke(ALIAS_DEFORMER_SOURCE, deformer);
            if (source == null) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_SOURCE_ID, source));
            if (!deformerId.value().equals(id)) continue;
            final boolean matchesDeformerClass =
                    requiredDeformerClassAlias == null || resolver.isInstance(requiredDeformerClassAlias, deformer);
            if (!matchesDeformerClass || !resolver.isInstance(ALIAS_WARP_SOURCE_CLASS, source)) {
                throw new IllegalArgumentException(notWarpMessage);
            }
            return new WarpDeformerMatch(deformer, source);
        }
        throw new NoSuchElementException("Deformer not found: " + deformerId.value());
    }

    private static Object resolveModelingDocument(final VerifiedMemberResolver resolver) {
        final Object app = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object document = app == null ? null : resolver.invoke(ALIAS_CURRENT_DOCUMENT, app);
        if (document == null || !resolver.isInstance(ALIAS_MODELING_DOCUMENT_CLASS, document)) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        return document;
    }

    private static List<?> readParametersOrNull(final VerifiedMemberResolver resolver, final Object model) {
        final Object parameterSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParameters = parameterSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, parameterSet);
        return rawParameters instanceof List<?> parameters ? parameters : null;
    }

    record ExtensionMatch(Object extension, int index) {}

    record ModelingContext(Object completePack, Object editMode) {}

    record ParameterTarget(Object parameter, Object source, Object guid, String guidValue) {}

    record WarpDeformerMatch(Object deformer, Object source) {}
}
