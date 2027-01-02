package dev.turboism.adapter.cubism.command.keyform;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Cohesive execution helper for {@code EDIT_EXTENSION_INTERPOLATION}.
 *
 * <p>Reuses Live2D Cubism Editor's native extended-interpolation Undo protocol for targets already
 * carrying {@code CExtendedInterpolationExtension}, and tracks first-time dynamic extension mounts
 * via {@code Undo_AddOrRemove_Extension} plus an event-driven {@code UndoRedoListener} so normal
 * and BlendShape extended interpolation edits undo, redo, and roll back cleanly.</p>
 */
public final class ExtendedInterpolationEditSupport {

    /** Selector alias for {@code CExtendedInterpolationExtension}. */
    public static final String MODELING_EXTENDED_INTERP_EXTENSION_CLASS =
            "cubism.editor-command.modeling.extended-interp.extension.class";

    /** Selector alias for {@code ACParameterControllableHandler$Undo_AddOrRemove_Extension.<init>}. */
    public static final String MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR =
            "cubism.editor-command.modeling.controllable-handler.undo-add-remove-extension.ctor";

    /** Selector alias for {@code ACUndoable.addUndoRedoListener(...)}. */
    public static final String MODELING_UNDOABLE_ADD_LISTENER = "cubism.editor-command.modeling.undoable.add-listener";

    /** Selector alias for the host {@code UndoRedoListener} functional interface. */
    public static final String MODELING_UNDO_LISTENER_CLASS = "cubism.editor-command.modeling.undo-listener.class";

    private static final String MODELING_MODEL_SOURCE_ALL_PARAMETERS =
            "cubism.editor-command.modeling.model-source.all-parameters";
    private static final String MODELING_MODEL_SOURCE_UPDATE_INSTANCES =
            "cubism.editor-command.modeling.model-source.update-instances";
    private static final String MODELING_ID_STRING = "cubism.editor-command.modeling.id.string";
    private static final String MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS =
            "cubism.editor-command.modeling.parameter-controllable-source.class";
    private static final String MODELING_EXTENDED_INTERP_INSTANCE =
            "cubism.editor-command.modeling.extended-interp.instance";
    private static final String MODELING_EXTENDED_INTERP_APPLY = "cubism.editor-command.modeling.extended-interp.apply";
    private static final String MODELING_EXTENDED_INTERP_TYPE_LINEAR =
            "cubism.editor-command.modeling.extended-interp.type.linear";
    private static final String MODELING_EXTENDED_INTERP_TYPE_ELLIPSE =
            "cubism.editor-command.modeling.extended-interp.type.ellipse";
    private static final String MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE =
            "cubism.editor-command.modeling.extended-interp.type.sns-curve";
    private static final String MODELING_CONTROLLABLE_GET_EXTENSIONS =
            "cubism.editor-command.modeling.controllable.get-extensions";
    private static final String MODELING_CONTROLLABLE_GET_HANDLER =
            "cubism.editor-command.modeling.controllable.get-handler";
    private static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT =
            "cubism.editor-command.modeling.controllable-handler.create-undo-grid-edit";
    private static final String MODELING_PARAMETER_GUID = "cubism.editor-command.modeling.parameter.guid";
    private static final String MODELING_PARAMETER_ID = "cubism.editor-command.modeling.parameter.id";
    private static final String MODELING_EDIT_MODE_BEGIN_EDIT = "cubism.editor-command.modeling.edit-mode.begin-edit";
    private static final String MODELING_EDIT_MODE_END_EDIT = "cubism.editor-command.modeling.edit-mode.end-edit";

    private static final String[] REQUIRED_ALIASES = {
        MODELING_MODEL_SOURCE_ALL_PARAMETERS,
        MODELING_MODEL_SOURCE_UPDATE_INSTANCES,
        MODELING_ID_STRING,
        MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
        MODELING_EXTENDED_INTERP_INSTANCE,
        MODELING_EXTENDED_INTERP_APPLY,
        ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_ADD_UNDO,
        ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_SYNC_OBJECTS,
        MODELING_EXTENDED_INTERP_EXTENSION_CLASS,
        MODELING_EXTENDED_INTERP_TYPE_LINEAR,
        MODELING_EXTENDED_INTERP_TYPE_ELLIPSE,
        MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE,
        MODELING_CONTROLLABLE_GET_EXTENSIONS,
        MODELING_CONTROLLABLE_GET_HANDLER,
        MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT,
        MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR,
        MODELING_UNDOABLE_ADD_LISTENER,
        MODELING_UNDO_LISTENER_CLASS,
        MODELING_PARAMETER_GUID,
        MODELING_PARAMETER_ID,
        MODELING_EDIT_MODE_BEGIN_EDIT,
        MODELING_EDIT_MODE_END_EDIT
    };

    private ExtendedInterpolationEditSupport() {}

    /**
     * Prebound verified host call-site handles used inside an {@code EDIT_EXTENSION_INTERPOLATION}
     * modeling transaction.
     *
     * @param getExtensions {@code ACParameterControllableSource.getExtensions()}
     * @param extensionClass {@code CExtendedInterpolationExtension} class check
     * @param extendedInterpAddUndo native {@code extendedInterpolation.addUndo(Iterable, GroupUndo)}
     * @param extendedInterpSyncObjects native {@code extendedInterpolation.syncObjects(Iterable, boolean)}
     * @param extendedInterpApply native {@code extendedInterpolation.apply(...)}
     * @param getHandler {@code ACParameterControllableSource.getHandler()}
     * @param createUndoGridEdit {@code ACParameterControllableHandler.createUndo_forKeyformGridSourceEdit(String)}
     * @param undoAddRemoveExtensionCtor {@code Undo_AddOrRemove_Extension.<init>(...)}
     * @param undoableAddListener {@code ACUndoable.addUndoRedoListener(UndoRedoListener)}
     * @param modelSourceUpdateInstances {@code CModelSource.updateInstances()}
     */
    public record CallSites(
            VerifiedMethodCallSite getExtensions,
            VerifiedClassCheck extensionClass,
            VerifiedMethodCallSite extendedInterpAddUndo,
            VerifiedMethodCallSite extendedInterpSyncObjects,
            VerifiedMethodCallSite extendedInterpApply,
            VerifiedMethodCallSite getHandler,
            VerifiedMethodCallSite createUndoGridEdit,
            VerifiedConstructorCallSite undoAddRemoveExtensionCtor,
            VerifiedMethodCallSite undoableAddListener,
            VerifiedMethodCallSite modelSourceUpdateInstances) {}

    /**
     * Returns a defensive copy of all modeling aliases required by {@code EDIT_EXTENSION_INTERPOLATION}.
     *
     * @return defensive copy of required modeling selector aliases
     */
    public static String[] requiredAliases() {
        return REQUIRED_ALIASES.clone();
    }

    /**
     * Checks whether every required modeling alias is present in {@code modelingCommandResolver}.
     *
     * @param modelingCommandResolver verified member resolver for modeling editor commands
     * @return {@code true} iff every required modeling alias is present in {@code modelingCommandResolver}
     */
    public static boolean hasAllRequiredAliases(final VerifiedMemberResolver modelingCommandResolver) {
        for (String alias : REQUIRED_ALIASES) {
            if (!modelingCommandResolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Executes the extended-interpolation edit body inside an active modeling edit transaction.
     *
     * @param modelingCommandResolver verified member resolver for functional listener proxying
     * @param callSites prebound verified host call sites
     * @param modelSource active host {@code CModelSource}
     * @param helper host extended-interpolation singleton instance
     * @param targets selected {@code ACParameterControllableSource} objects
     * @param groupUndo active host {@code GroupUndo} for the modeling transaction
     * @param paramGuid target parameter {@code CParameterGuid}
     * @param hostType host extended-interpolation type enum constant
     * @param divisionCount requested interpolation division count
     * @param radius requested interpolation radius
     * @param admitUndoable callback that adds an {@code ACUndoable} item to {@code groupUndo}
     * @return {@code true} when the edit completes normally
     */
    public static boolean applyInTransaction(
            final VerifiedMemberResolver modelingCommandResolver,
            final CallSites callSites,
            final Object modelSource,
            final Object helper,
            final List<?> targets,
            final Object groupUndo,
            final Object paramGuid,
            final Object hostType,
            final int divisionCount,
            final float radius,
            final Consumer<Object> admitUndoable) {
        if (groupUndo == null) {
            throw new IllegalStateException("Active GroupUndo is required before Edit Extension Interpolation");
        }
        final VerifiedMethodCallSite getExtensions = callSites.getExtensions();
        final VerifiedClassCheck extClass = callSites.extensionClass();
        final List<Object> withExtension = new ArrayList<>();
        final List<Object> withoutExtension = new ArrayList<>();
        for (Object target : targets) {
            if (hasExtendedInterpolationExtension(getExtensions, extClass, target)) {
                withExtension.add(target);
            } else {
                withoutExtension.add(target);
            }
        }
        if (!withExtension.isEmpty()) {
            callSites.extendedInterpAddUndo().invoke(helper, withExtension, groupUndo);
        }
        final VerifiedMethodCallSite getHandler = callSites.getHandler();
        final VerifiedMethodCallSite createGridUndo = callSites.createUndoGridEdit();
        for (Object target : withoutExtension) {
            final Object handler = getHandler.invoke(target);
            if (handler == null) {
                throw new IllegalStateException(
                        "Controllable handler resolved to null before Edit Extension Interpolation");
            }
            final Object gridUndo = createGridUndo.invoke(handler, "Edit Extension Interpolation");
            admitUndoable.accept(gridUndo);
        }
        Throwable applyFailure = null;
        try {
            callSites
                    .extendedInterpApply()
                    .invoke(
                            helper,
                            targets,
                            paramGuid,
                            hostType,
                            Integer.valueOf(divisionCount),
                            Float.valueOf(radius));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: preserved across finally extension-undo admission before rollback
            applyFailure = failure;
            throw failure;
        } finally {
            if (!withoutExtension.isEmpty()) {
                try {
                    admitNewlyMountedExtensionUndos(
                            modelingCommandResolver,
                            callSites,
                            modelSource,
                            withoutExtension,
                            groupUndo,
                            helper,
                            admitUndoable);
                } catch (RuntimeException | Error cleanupFailure) {
                    // @containment-exempt: merged with primary applyFailure preserving fatal priority
                    if (applyFailure != null) {
                        throw FatalErrors.propagate(FatalErrors.mergeForCleanup(cleanupFailure, applyFailure));
                    }
                    throw cleanupFailure;
                }
            }
        }
        return true;
    }

    private static boolean hasExtendedInterpolationExtension(
            final VerifiedMethodCallSite getExtensions, final VerifiedClassCheck extClass, final Object target) {
        final Object rawExts = getExtensions.invoke(target);
        if (!(rawExts instanceof List<?> extensions)) {
            return false;
        }
        for (Object ext : extensions) {
            if (ext != null && extClass.isInstance(ext)) {
                return true;
            }
        }
        return false;
    }

    private static void admitNewlyMountedExtensionUndos(
            final VerifiedMemberResolver modelingCommandResolver,
            final CallSites callSites,
            final Object modelSource,
            final List<Object> withoutExtension,
            final Object groupUndo,
            final Object helper,
            final Consumer<Object> admitUndoable) {
        final VerifiedMethodCallSite getExtensions = callSites.getExtensions();
        final VerifiedClassCheck extClass = callSites.extensionClass();
        final VerifiedConstructorCallSite undoAddRemoveCtor = callSites.undoAddRemoveExtensionCtor();
        final List<Object> newlyMountedTargets = new ArrayList<>();
        final Set<Object> newlyMountedSet = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object target : withoutExtension) {
            final Object rawExts = getExtensions.invoke(target);
            if (!(rawExts instanceof List<?> currentExts)) {
                continue;
            }
            for (int i = 0; i < currentExts.size(); i++) {
                final Object ext = currentExts.get(i);
                if (ext != null && extClass.isInstance(ext)) {
                    final Object extUndo = undoAddRemoveCtor.construct(target, ext, Integer.valueOf(i), Boolean.TRUE);
                    admitUndoable.accept(extUndo);
                    if (newlyMountedSet.add(target)) {
                        newlyMountedTargets.add(target);
                    }
                }
            }
        }
        if (!newlyMountedTargets.isEmpty()) {
            final List<Object> syncSnapshot = List.copyOf(newlyMountedTargets);
            final Object listener =
                    modelingCommandResolver.createFunctionalProxy(MODELING_UNDO_LISTENER_CLASS, ignored -> {
                        callSites.extendedInterpSyncObjects().invoke(helper, syncSnapshot, Boolean.TRUE);
                        callSites.modelSourceUpdateInstances().invoke(modelSource);
                        return null;
                    });
            if (Boolean.FALSE.equals(callSites.undoableAddListener().invoke(groupUndo, listener))) {
                throw new IllegalStateException("Cubism rejected extended-interpolation Undo listener");
            }
        }
    }
}
