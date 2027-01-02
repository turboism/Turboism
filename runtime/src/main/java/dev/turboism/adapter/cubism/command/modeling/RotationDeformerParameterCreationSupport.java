package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Atomic transaction helper for {@code ADD_PARAMETER_FOR_ROTATION_DEFORMER}.
 *
 * <p>Creates a custom {@code CParameterSource} with exact caller-supplied {@code parameterId},
 * {@code parameterName}, and clamped {@code insertIndex}, binds keyforms to all selected rotation
 * deformers, refreshes model instances, and updates each keyform angle to {@code currentAngle -
 * paramValue}.
 */
public final class RotationDeformerParameterCreationSupport {

    private RotationDeformerParameterCreationSupport() {}

    /**
     * Pair of selected {@code CRotationDeformerSource} and its resolved runtime {@code
     * CRotationDeformer}.
     *
     * @param source the selected {@code CRotationDeformerSource}
     * @param deformer the resolved runtime {@code CRotationDeformer}
     */
    public record RotationDeformerTarget(Object source, Object deformer) {}

    /**
     * Prebound verified host call sites required by {@link #collectTargets} and {@link
     * #executeTransaction}.
     *
     * @param rotationDeformerSourceClass class check for {@code CRotationDeformerSource}
     * @param deformerSourceGuid {@code ACDeformerSource.getGuid()}
     * @param modelGetRotationDeformer {@code CModel.getRotationDeformer(CDeformerGuid)}
     * @param controllableCurrentKeyform {@code ACParameterControllable.getCurrentKeyform()}
     * @param rotationDeformerFormClass class check for {@code CRotationDeformerForm}
     * @param rotationDeformerFormGetAngle {@code CRotationDeformerForm.getAngle()}
     * @param rotationDeformerFormSetAngle {@code CRotationDeformerForm.setAngle(float)}
     * @param parameterSourceTypeNormalStaticField static field for {@code CParameterSource$Type.NORMAL}
     * @param newParameterSource constructor for {@code CParameterSource}
     * @param parameterGuid {@code CParameterSource.getGuid()}
     * @param modelSourceRootParameterGroup {@code CModelSource.getRootParameterGroup()}
     * @param parameterGroupChildren {@code CParameterGroup.getChildren()}
     * @param modelSourceHandler {@code CModelSource.getHandler()}
     * @param modelHandlerAddParameter {@code ModelHandler.a(CParameterGroup, CParameterSource, int)}
     * @param controllableKeyformGrid {@code ACParameterControllableSource.getKeyformGridSource()}
     * @param keyformGridContainsParameter {@code CKeyformGridSource.contains(CParameterGuid)}
     * @param controllableGetHandler {@code ACParameterControllableSource.getHandler()}
     * @param controllableHandlerCreateUndoGridEdit {@code ACParameterControllableHandler.createUndo_forKeyformGridSourceEdit(String)}
     * @param keyformGridAddKey {@code CKeyformGridSource.addKey(float, CParameterGuid)}
     * @param modelSourceSetup {@code CModelSource.setup()}
     * @param modelSourceUpdateInstances {@code CModelSource.updateModelInstances()}
     * @param modelParameterSet {@code CModel.getParameterSet()}
     * @param parameterSetDeepCopy {@code CParameterSet.deepCopy(CParameterSet)}
     * @param parameterSetSetDefaultValues {@code CParameterSet.setDefaultValues()}
     * @param parameterSetSetValue {@code CParameterSet.setValue(CParameterGuid, float)}
     * @param keyformGridFindKeyform {@code CKeyformGridSource.findKeyform(CParameterSet)}
     * @param keyformOnGridFormGuid {@code KeyformOnGrid.getFormGuid()}
     * @param controllableKeyform {@code ACParameterControllableSource.getKeyForm(CFormGuid)}
     * @param useKeyformUtils whether Cubism {@code 5.2.00+} {@code KeyformUtils} binding is active
     * @param keyformUtilsInstanceStaticField optional static field for {@code KeyformUtils} singleton
     * @param newKeyformUtilsKeyParam optional constructor for {@code KeyformUtils$a}
     * @param keyformUtilsAddKey optional {@code KeyformUtils.a(ACParameterControllableSource, KeyformUtils$a)}
     */
    public record HostCallSites(
            VerifiedClassCheck rotationDeformerSourceClass,
            VerifiedMethodCallSite deformerSourceGuid,
            VerifiedMethodCallSite modelGetRotationDeformer,
            VerifiedMethodCallSite controllableCurrentKeyform,
            VerifiedClassCheck rotationDeformerFormClass,
            VerifiedMethodCallSite rotationDeformerFormGetAngle,
            VerifiedMethodCallSite rotationDeformerFormSetAngle,
            VerifiedFieldHandle parameterSourceTypeNormalStaticField,
            VerifiedConstructorCallSite newParameterSource,
            VerifiedMethodCallSite parameterGuid,
            VerifiedMethodCallSite modelSourceRootParameterGroup,
            VerifiedMethodCallSite parameterGroupChildren,
            VerifiedMethodCallSite modelSourceHandler,
            VerifiedMethodCallSite modelHandlerAddParameter,
            VerifiedMethodCallSite controllableKeyformGrid,
            VerifiedMethodCallSite keyformGridContainsParameter,
            VerifiedMethodCallSite controllableGetHandler,
            VerifiedMethodCallSite controllableHandlerCreateUndoGridEdit,
            VerifiedMethodCallSite keyformGridAddKey,
            VerifiedMethodCallSite modelSourceSetup,
            VerifiedMethodCallSite modelSourceUpdateInstances,
            VerifiedMethodCallSite modelParameterSet,
            VerifiedMethodCallSite parameterSetDeepCopy,
            VerifiedMethodCallSite parameterSetSetDefaultValues,
            VerifiedMethodCallSite parameterSetSetValue,
            VerifiedMethodCallSite keyformGridFindKeyform,
            VerifiedMethodCallSite keyformOnGridFormGuid,
            VerifiedMethodCallSite controllableKeyform,
            boolean useKeyformUtils,
            VerifiedFieldHandle keyformUtilsInstanceStaticField,
            VerifiedConstructorCallSite newKeyformUtilsKeyParam,
            VerifiedMethodCallSite keyformUtilsAddKey) {}

    /**
     * Collects selected {@code CRotationDeformerSource} objects and resolves each to its runtime
     * {@code CRotationDeformer}.
     *
     * @param selected currently selected modeling objects
     * @param model runtime {@code CModel}
     * @param sites verified host call sites
     * @return resolved rotation deformer targets (possibly empty)
     */
    public static List<RotationDeformerTarget> collectTargets(
            final List<?> selected, final Object model, final HostCallSites sites) {
        final List<RotationDeformerTarget> targets = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (!sites.rotationDeformerSourceClass().isInstance(obj)) {
                continue;
            }
            final Object guid = sites.deformerSourceGuid().invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object deformer = sites.modelGetRotationDeformer().invoke(model, guid);
            if (deformer != null) {
                targets.add(new RotationDeformerTarget(obj, deformer));
            }
        }
        return targets;
    }

    /**
     * Executes the atomic parameter creation, deformer keyform binding, and angle update inside an
     * active modeling edit transaction.
     *
     * @param request the command request
     * @param model runtime {@code CModel}
     * @param modelSource {@code CModelSource}
     * @param parameterId constructed {@code CParameterId}
     * @param rotationTargets non-empty list of selected rotation deformer targets
     * @param sites verified host call sites
     * @param undoAdmitter callback admitting each host {@code ACUndoable} into the active {@code GroupUndo}
     * @return {@code true} if the transaction succeeded, or {@code false} to abort and roll back
     */
    public static boolean executeTransaction(
            final EditorAddParameterForRotationDeformerRequest request,
            final Object model,
            final Object modelSource,
            final Object parameterId,
            final List<RotationDeformerTarget> rotationTargets,
            final HostCallSites sites,
            final Consumer<Object> undoAdmitter) {
        final float[] initialAngles = new float[rotationTargets.size()];
        for (int i = 0; i < rotationTargets.size(); i++) {
            final Object currentKeyform = sites.controllableCurrentKeyform()
                    .invoke(rotationTargets.get(i).deformer());
            if (!sites.rotationDeformerFormClass().isInstance(currentKeyform)) {
                return false;
            }
            initialAngles[i] = ((Number) sites.rotationDeformerFormGetAngle().invoke(currentKeyform)).floatValue();
        }

        final float angleRange = request.angleRange();
        final Object normalType = sites.parameterSourceTypeNormalStaticField().readStatic();
        final Object parameterSource = sites.newParameterSource()
                .construct(parameterId, request.parameterName(), -angleRange, angleRange, 0.0f, "", null, normalType);
        final Object parameterGuid = sites.parameterGuid().invoke(parameterSource);
        if (parameterGuid == null) {
            throw new IllegalStateException("Newly constructed CParameterSource has null guid");
        }

        final Object rootGroup = sites.modelSourceRootParameterGroup().invoke(modelSource);
        if (rootGroup == null) {
            return false;
        }
        final Object rawChildren = sites.parameterGroupChildren().invoke(rootGroup);
        final int childCount = rawChildren instanceof List<?> children ? children.size() : 0;
        final int clampedIndex = Math.max(0, Math.min(request.insertIndex(), childCount));
        final Object modelHandler = sites.modelSourceHandler().invoke(modelSource);
        final Object addParamUndo =
                sites.modelHandlerAddParameter().invoke(modelHandler, rootGroup, parameterSource, clampedIndex);
        undoAdmitter.accept(addParamUndo);

        final boolean useKeyformUtils = sites.useKeyformUtils();
        final Object keyformUtils =
                useKeyformUtils ? sites.keyformUtilsInstanceStaticField().readStatic() : null;
        final Object keyParam = useKeyformUtils
                ? sites.newKeyformUtilsKeyParam().construct(parameterGuid, List.of(0.0f, -angleRange, angleRange))
                : null;
        for (RotationDeformerTarget target : rotationTargets) {
            final Object keyformGrid = sites.controllableKeyformGrid().invoke(target.source());
            if (keyformGrid == null
                    || Boolean.TRUE.equals(sites.keyformGridContainsParameter().invoke(keyformGrid, parameterGuid))) {
                return false;
            }
            final Object handler = sites.controllableGetHandler().invoke(target.source());
            final Object gridUndo = sites.controllableHandlerCreateUndoGridEdit()
                    .invoke(handler, "Add Parameter For Rotation Deformer");
            undoAdmitter.accept(gridUndo);
            if (useKeyformUtils) {
                sites.keyformUtilsAddKey().invoke(keyformUtils, target.source(), keyParam);
            } else {
                sites.keyformGridAddKey().invoke(keyformGrid, 0.0f, parameterGuid);
                sites.keyformGridAddKey().invoke(keyformGrid, -angleRange, parameterGuid);
                sites.keyformGridAddKey().invoke(keyformGrid, angleRange, parameterGuid);
            }
        }

        sites.modelSourceSetup().invoke(modelSource);
        sites.modelSourceUpdateInstances().invoke(modelSource);

        final Object parameterSet = sites.modelParameterSet().invoke(model);
        final Object parameterSetCopy = sites.parameterSetDeepCopy().invoke(parameterSet, (Object) null);
        sites.parameterSetSetDefaultValues().invoke(parameterSetCopy);

        final float[] keyValues = {-angleRange, 0.0f, angleRange};
        for (int i = 0; i < rotationTargets.size(); i++) {
            final Object source = rotationTargets.get(i).source();
            final float currentAngle = initialAngles[i];
            final Object keyformGrid = sites.controllableKeyformGrid().invoke(source);
            for (float paramValue : keyValues) {
                sites.parameterSetSetValue().invoke(parameterSetCopy, parameterGuid, paramValue);
                final Object keyformOnGrid = sites.keyformGridFindKeyform().invoke(keyformGrid, parameterSetCopy);
                if (keyformOnGrid == null) {
                    throw new IllegalStateException("Keyform not found on grid for parameter value " + paramValue);
                }
                final Object formGuid = sites.keyformOnGridFormGuid().invoke(keyformOnGrid);
                final Object keyform = sites.controllableKeyform().invoke(source, formGuid);
                if (!sites.rotationDeformerFormClass().isInstance(keyform)) {
                    throw new IllegalStateException("Expected rotation deformer keyform for form guid " + formGuid);
                }
                sites.rotationDeformerFormSetAngle().invoke(keyform, currentAngle - paramValue);
            }
        }
        return true;
    }
}
