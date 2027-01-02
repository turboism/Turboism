package dev.turboism.adapter.cubism.command.keyform;

import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Cohesive execution helper for 4-corner attribute snapshot/restore and attribute-level synthesis
 * across Drawable, Deformer, Part, and Alias (Cubism 5.3.00+) keyforms.
 */
public final class AutoBlend4CornerPropertySupport {

    /** Selector alias for {@code ACDrawableForm.getMultiplyColor()}. */
    public static final String MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.drawable-form.get-multiply-color";

    /** Selector alias for {@code ACDrawableForm.getScreenColor()}. */
    public static final String MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.drawable-form.get-screen-color";

    /** Selector alias for {@code ACDeformerForm.getOpacity()}. */
    public static final String MODELING_DEFORMER_FORM_GET_OPACITY =
            "cubism.editor-command.modeling.deformer-form.get-opacity";

    /** Selector alias for {@code ACDeformerForm.setOpacity(float)}. */
    public static final String MODELING_DEFORMER_FORM_SET_OPACITY =
            "cubism.editor-command.modeling.deformer-form.set-opacity";

    /** Selector alias for {@code ACDeformerForm.getMultiplyColor()}. */
    public static final String MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.deformer-form.get-multiply-color";

    /** Selector alias for {@code ACDeformerForm.getScreenColor()}. */
    public static final String MODELING_DEFORMER_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.deformer-form.get-screen-color";

    /** Selector alias for {@code CPartSource}. */
    public static final String MODELING_PART_SOURCE_CLASS = "cubism.editor-command.modeling.part-source.class";

    /** Selector alias for {@code CPartForm.getOpacity()}. */
    public static final String MODELING_PART_FORM_GET_OPACITY = "cubism.editor-command.modeling.part-form.get-opacity";

    /** Selector alias for {@code CPartForm.setOpacity(float)}. */
    public static final String MODELING_PART_FORM_SET_OPACITY = "cubism.editor-command.modeling.part-form.set-opacity";

    /** Selector alias for {@code CPartForm.getDrawOrder()}. */
    public static final String MODELING_PART_FORM_GET_DRAW_ORDER =
            "cubism.editor-command.modeling.part-form.get-draw-order";

    /** Selector alias for {@code CPartForm.setDrawOrder(int)}. */
    public static final String MODELING_PART_FORM_SET_DRAW_ORDER =
            "cubism.editor-command.modeling.part-form.set-draw-order";

    /** Selector alias for {@code CPartForm.getMultiplyColor()}. */
    public static final String MODELING_PART_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.part-form.get-multiply-color";

    /** Selector alias for {@code CPartForm.getScreenColor()}. */
    public static final String MODELING_PART_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.part-form.get-screen-color";

    /** Selector alias for {@code CAliasSource} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_SOURCE_CLASS = "cubism.editor-command.modeling.alias-source.class";

    /** Selector alias for {@code CAliasForm} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_CLASS = "cubism.editor-command.modeling.alias-form.class";

    /** Selector alias for {@code CAliasForm.getOpacity()} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_GET_OPACITY =
            "cubism.editor-command.modeling.alias-form.get-opacity";

    /** Selector alias for {@code CAliasForm.setOpacity(float)} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_SET_OPACITY =
            "cubism.editor-command.modeling.alias-form.set-opacity";

    /** Selector alias for {@code CAliasForm.getDrawOrder()} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_GET_DRAW_ORDER =
            "cubism.editor-command.modeling.alias-form.get-draw-order";

    /** Selector alias for {@code CAliasForm.setDrawOrder(int)} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_SET_DRAW_ORDER =
            "cubism.editor-command.modeling.alias-form.set-draw-order";

    /** Selector alias for {@code CAliasForm.getMultiplyColor()} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.alias-form.get-multiply-color";

    /** Selector alias for {@code CAliasForm.getScreenColor()} (Cubism 5.3.00+). */
    public static final String MODELING_ALIAS_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.alias-form.get-screen-color";

    /** Selector alias for {@code CFloatColor.getR()}. */
    public static final String MODELING_FLOAT_COLOR_GET_R = "cubism.editor-command.modeling.float-color.get-r";

    /** Selector alias for {@code CFloatColor.getG()}. */
    public static final String MODELING_FLOAT_COLOR_GET_G = "cubism.editor-command.modeling.float-color.get-g";

    /** Selector alias for {@code CFloatColor.getB()}. */
    public static final String MODELING_FLOAT_COLOR_GET_B = "cubism.editor-command.modeling.float-color.get-b";

    /** Selector alias for {@code CFloatColor.getA()}. */
    public static final String MODELING_FLOAT_COLOR_GET_A = "cubism.editor-command.modeling.float-color.get-a";

    /** Selector alias for {@code CFloatColor.setR(float)}. */
    public static final String MODELING_FLOAT_COLOR_SET_R = "cubism.editor-command.modeling.float-color.set-r";

    /** Selector alias for {@code CFloatColor.setG(float)}. */
    public static final String MODELING_FLOAT_COLOR_SET_G = "cubism.editor-command.modeling.float-color.set-g";

    /** Selector alias for {@code CFloatColor.setB(float)}. */
    public static final String MODELING_FLOAT_COLOR_SET_B = "cubism.editor-command.modeling.float-color.set-b";

    /** Selector alias for {@code CFloatColor.setA(float)}. */
    public static final String MODELING_FLOAT_COLOR_SET_A = "cubism.editor-command.modeling.float-color.set-a";

    /** Selector alias for {@code CFloatColor.clamp()}. */
    public static final String MODELING_FLOAT_COLOR_CLAMP = "cubism.editor-command.modeling.float-color.clamp";

    private static final float KEY_VALUE_EPSILON = 1e-4f;
    private static final int DRAW_ORDER_MIN = 0;
    private static final int DRAW_ORDER_MAX = 1000;

    private AutoBlend4CornerPropertySupport() {}

    /** Callback for admitting a native SimpleUndo snapshot into the active GroupUndo. */
    @FunctionalInterface
    public interface UndoAdmitter {
        /**
         * Admits a SimpleUndo entry for {@code target} into {@code groupUndo}.
         *
         * @param groupUndo active host GroupUndo
         * @param label undo entry label
         * @param target host form object being mutated
         */
        void admitSimpleUndo(Object groupUndo, String label, Object target);
    }

    /** Resolved attribute call-sites for a specific keyform subtype. */
    private record FormAttributeAccess(
            VerifiedMethodCallSite getOpacity,
            VerifiedMethodCallSite setOpacity,
            VerifiedMethodCallSite getDrawOrder,
            VerifiedMethodCallSite setDrawOrder,
            VerifiedMethodCallSite getMultiplyColor,
            VerifiedMethodCallSite getScreenColor) {}

    /** RGBA color snapshot captured from a host {@code CFloatColor}. */
    private record ColorSnapshot(float r, float g, float b, float a) {}

    /**
     * Snapshot of disabled attributes on a single keyform captured before native 4-corner blending
     * and restored immediately afterward.
     */
    public static final class DisabledAttributeSnapshot {
        private final Object form;
        private final FormAttributeAccess access;
        private final Float opacity;
        private final Integer drawOrder;
        private final ColorSnapshot multiplyColor;
        private final ColorSnapshot screenColor;

        private DisabledAttributeSnapshot(
                final Object form,
                final FormAttributeAccess access,
                final Float opacity,
                final Integer drawOrder,
                final ColorSnapshot multiplyColor,
                final ColorSnapshot screenColor) {
            this.form = form;
            this.access = access;
            this.opacity = opacity;
            this.drawOrder = drawOrder;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
        }
    }

    private record GridCoordinateEntry(float v1, float v2, Object formGuid) {}

    /**
     * Prebound host call-sites passed from the keyform command executor so this sub-package
     * remains strictly acyclic with respect to {@code dev.turboism.adapter.cubism.command}.
     *
     * @param drawableSourceClass optional {@code ACDrawableSource} type check
     * @param deformerSourceClass optional {@code ACDeformerSource} type check
     * @param partSourceClass optional {@code CPartSource} type check
     * @param aliasSourceClass optional {@code CAliasSource} type check (5.3.00+)
     * @param drawableGetOpacity optional {@code ACDrawableForm.getOpacity}
     * @param drawableSetOpacity optional {@code ACDrawableForm.setOpacity}
     * @param drawableGetDrawOrder optional {@code ACDrawableForm.getDrawOrder}
     * @param drawableSetDrawOrder optional {@code ACDrawableForm.setDrawOrder}
     * @param drawableGetMultiplyColor optional {@code ACDrawableForm.getMultiplyColor}
     * @param drawableGetScreenColor optional {@code ACDrawableForm.getScreenColor}
     * @param deformerGetOpacity optional {@code ACDeformerForm.getOpacity}
     * @param deformerSetOpacity optional {@code ACDeformerForm.setOpacity}
     * @param deformerGetMultiplyColor optional {@code ACDeformerForm.getMultiplyColor}
     * @param deformerGetScreenColor optional {@code ACDeformerForm.getScreenColor}
     * @param partGetOpacity optional {@code CPartForm.getOpacity} (5.3.00+)
     * @param partSetOpacity optional {@code CPartForm.setOpacity} (5.3.00+)
     * @param partGetDrawOrder optional {@code CPartForm.getDrawOrder}
     * @param partSetDrawOrder optional {@code CPartForm.setDrawOrder}
     * @param partGetMultiplyColor optional {@code CPartForm.getMultiplyColor} (5.3.00+)
     * @param partGetScreenColor optional {@code CPartForm.getScreenColor} (5.3.00+)
     * @param aliasGetOpacity optional {@code CAliasForm.getOpacity} (5.3.00+)
     * @param aliasSetOpacity optional {@code CAliasForm.setOpacity} (5.3.00+)
     * @param aliasGetDrawOrder optional {@code CAliasForm.getDrawOrder} (5.3.00+)
     * @param aliasSetDrawOrder optional {@code CAliasForm.setDrawOrder} (5.3.00+)
     * @param aliasGetMultiplyColor optional {@code CAliasForm.getMultiplyColor} (5.3.00+)
     * @param aliasGetScreenColor optional {@code CAliasForm.getScreenColor} (5.3.00+)
     * @param floatColorGetR {@code CFloatColor.getR}
     * @param floatColorGetG {@code CFloatColor.getG}
     * @param floatColorGetB {@code CFloatColor.getB}
     * @param floatColorGetA {@code CFloatColor.getA}
     * @param floatColorSetR {@code CFloatColor.setR}
     * @param floatColorSetG {@code CFloatColor.setG}
     * @param floatColorSetB {@code CFloatColor.setB}
     * @param floatColorSetA {@code CFloatColor.setA}
     * @param floatColorClamp optional {@code CFloatColor.clamp}
     * @param controllableKeyformGrid {@code ACParameterControllableSource.getKeyformGrid}
     * @param controllableKeyform {@code ACParameterControllableSource.getKeyform}
     * @param keyformGridKeyformsOnGrid {@code KeyformGridSource.getKeyformsOnGrid}
     * @param keyformOnGridFormGuid {@code KeyformOnGrid.getFormGuid}
     * @param keyformOnGridAccessKey optional {@code KeyformOnGrid.getAccessKey}
     * @param keyformGridAccessKeyKeys optional {@code KeyformGridAccessKey.getKeys}
     * @param keyOnParameterGuid optional {@code KeyOnParameter.getParameterGuid}
     * @param keyOnParameterValue optional {@code KeyOnParameter.getValue}
     * @param parameterGuid optional {@code CParameterSource.getGuid}
     * @param parameterMinValue optional {@code CParameterSource.getMinValue}
     * @param parameterMaxValue optional {@code CParameterSource.getMaxValue}
     * @param parameterDefaultValue optional {@code CParameterSource.getDefaultValue}
     */
    public record CallSites(
            VerifiedClassCheck drawableSourceClass,
            VerifiedClassCheck deformerSourceClass,
            VerifiedClassCheck partSourceClass,
            VerifiedClassCheck aliasSourceClass,
            VerifiedMethodCallSite drawableGetOpacity,
            VerifiedMethodCallSite drawableSetOpacity,
            VerifiedMethodCallSite drawableGetDrawOrder,
            VerifiedMethodCallSite drawableSetDrawOrder,
            VerifiedMethodCallSite drawableGetMultiplyColor,
            VerifiedMethodCallSite drawableGetScreenColor,
            VerifiedMethodCallSite deformerGetOpacity,
            VerifiedMethodCallSite deformerSetOpacity,
            VerifiedMethodCallSite deformerGetMultiplyColor,
            VerifiedMethodCallSite deformerGetScreenColor,
            VerifiedMethodCallSite partGetOpacity,
            VerifiedMethodCallSite partSetOpacity,
            VerifiedMethodCallSite partGetDrawOrder,
            VerifiedMethodCallSite partSetDrawOrder,
            VerifiedMethodCallSite partGetMultiplyColor,
            VerifiedMethodCallSite partGetScreenColor,
            VerifiedMethodCallSite aliasGetOpacity,
            VerifiedMethodCallSite aliasSetOpacity,
            VerifiedMethodCallSite aliasGetDrawOrder,
            VerifiedMethodCallSite aliasSetDrawOrder,
            VerifiedMethodCallSite aliasGetMultiplyColor,
            VerifiedMethodCallSite aliasGetScreenColor,
            VerifiedMethodCallSite floatColorGetR,
            VerifiedMethodCallSite floatColorGetG,
            VerifiedMethodCallSite floatColorGetB,
            VerifiedMethodCallSite floatColorGetA,
            VerifiedMethodCallSite floatColorSetR,
            VerifiedMethodCallSite floatColorSetG,
            VerifiedMethodCallSite floatColorSetB,
            VerifiedMethodCallSite floatColorSetA,
            VerifiedMethodCallSite floatColorClamp,
            VerifiedMethodCallSite controllableKeyformGrid,
            VerifiedMethodCallSite controllableKeyform,
            VerifiedMethodCallSite keyformGridKeyformsOnGrid,
            VerifiedMethodCallSite keyformOnGridFormGuid,
            VerifiedMethodCallSite keyformOnGridAccessKey,
            VerifiedMethodCallSite keyformGridAccessKeyKeys,
            VerifiedMethodCallSite keyOnParameterGuid,
            VerifiedMethodCallSite keyOnParameterValue,
            VerifiedMethodCallSite parameterGuid,
            VerifiedMethodCallSite parameterMinValue,
            VerifiedMethodCallSite parameterMaxValue,
            VerifiedMethodCallSite parameterDefaultValue) {}

    private static FormAttributeAccess resolveAttributeAccess(final CallSites cs, final Object target) {
        if (target == null) {
            return null;
        }
        if (cs.drawableSourceClass() != null && cs.drawableSourceClass().isInstance(target)) {
            return new FormAttributeAccess(
                    cs.drawableGetOpacity(),
                    cs.drawableSetOpacity(),
                    cs.drawableGetDrawOrder(),
                    cs.drawableSetDrawOrder(),
                    cs.drawableGetMultiplyColor(),
                    cs.drawableGetScreenColor());
        }
        if (cs.deformerSourceClass() != null && cs.deformerSourceClass().isInstance(target)) {
            return new FormAttributeAccess(
                    cs.deformerGetOpacity(),
                    cs.deformerSetOpacity(),
                    null,
                    null,
                    cs.deformerGetMultiplyColor(),
                    cs.deformerGetScreenColor());
        }
        if (cs.partSourceClass() != null && cs.partSourceClass().isInstance(target)) {
            return new FormAttributeAccess(
                    cs.partGetOpacity(),
                    cs.partSetOpacity(),
                    cs.partGetDrawOrder(),
                    cs.partSetDrawOrder(),
                    cs.partGetMultiplyColor(),
                    cs.partGetScreenColor());
        }
        if (cs.aliasSourceClass() != null && cs.aliasSourceClass().isInstance(target)) {
            return new FormAttributeAccess(
                    cs.aliasGetOpacity(),
                    cs.aliasSetOpacity(),
                    cs.aliasGetDrawOrder(),
                    cs.aliasSetDrawOrder(),
                    cs.aliasGetMultiplyColor(),
                    cs.aliasGetScreenColor());
        }
        return null;
    }

    /**
     * Captures disabled attributes on all grid keyforms of {@code geometryTargets} prior to native
     * {@code applyAutoBlend4Corner}.
     *
     * @param cs prebound keyform call-sites
     * @param geometryTargets geometry targets passed to native 4-corner blend
     * @param request auto-blend request
     * @return snapshots to restore after native blending
     */
    public static List<DisabledAttributeSnapshot> snapshotDisabledAttributes(
            final CallSites cs, final List<?> geometryTargets, final EditorAutoBlend4CornerRequest request) {
        final boolean saveOpacity = !request.blendOpacity();
        final boolean saveDrawOrder = !request.blendDrawOrder();
        final boolean saveMultiply = !request.blendMultiplyColor();
        final boolean saveScreen = !request.blendScreenColor();
        if (!saveOpacity && !saveDrawOrder && !saveMultiply && !saveScreen) {
            return List.of();
        }
        final VerifiedMethodCallSite getKeyformGrid = cs.controllableKeyformGrid();
        final VerifiedMethodCallSite getKeyform = cs.controllableKeyform();
        final VerifiedMethodCallSite getKeyformsOnGrid = cs.keyformGridKeyformsOnGrid();
        final VerifiedMethodCallSite getFormGuid = cs.keyformOnGridFormGuid();
        if (getKeyformGrid == null || getKeyform == null || getKeyformsOnGrid == null || getFormGuid == null) {
            return List.of();
        }

        final List<DisabledAttributeSnapshot> snapshots = new ArrayList<>();
        final Set<Object> seenForms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : geometryTargets) {
            final FormAttributeAccess access = resolveAttributeAccess(cs, obj);
            if (access == null) {
                continue;
            }
            final Object grid = getKeyformGrid.invoke(obj);
            if (grid == null) {
                continue;
            }
            final Object rawEntries = getKeyformsOnGrid.invoke(grid);
            if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
                continue;
            }
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                final Object formGuid = getFormGuid.invoke(entry);
                if (formGuid == null) {
                    continue;
                }
                final Object form = getKeyform.invoke(obj, formGuid);
                if (form == null || !seenForms.add(form)) {
                    continue;
                }
                final Float savedOpacity = (saveOpacity && access.getOpacity() != null && access.setOpacity() != null)
                        ? (Float) access.getOpacity().invoke(form)
                        : null;
                final Integer savedDrawOrder =
                        (saveDrawOrder && access.getDrawOrder() != null && access.setDrawOrder() != null)
                                ? (Integer) access.getDrawOrder().invoke(form)
                                : null;
                final ColorSnapshot savedMultiply = (saveMultiply && access.getMultiplyColor() != null)
                        ? snapshotColor(cs, access.getMultiplyColor().invoke(form))
                        : null;
                final ColorSnapshot savedScreen = (saveScreen && access.getScreenColor() != null)
                        ? snapshotColor(cs, access.getScreenColor().invoke(form))
                        : null;
                if (savedOpacity != null || savedDrawOrder != null || savedMultiply != null || savedScreen != null) {
                    snapshots.add(new DisabledAttributeSnapshot(
                            form, access, savedOpacity, savedDrawOrder, savedMultiply, savedScreen));
                }
            }
        }
        return snapshots;
    }

    /**
     * Restores previously snapshotted disabled attributes after native {@code applyAutoBlend4Corner}.
     *
     * @param cs prebound keyform call-sites
     * @param snapshots snapshots returned by {@link #snapshotDisabledAttributes}
     */
    public static void restoreDisabledAttributes(final CallSites cs, final List<DisabledAttributeSnapshot> snapshots) {
        for (DisabledAttributeSnapshot snapshot : snapshots) {
            final Object form = snapshot.form;
            final FormAttributeAccess access = snapshot.access;
            if (snapshot.opacity != null) {
                access.setOpacity().invoke(form, snapshot.opacity);
            }
            if (snapshot.drawOrder != null) {
                access.setDrawOrder().invoke(form, snapshot.drawOrder);
            }
            if (snapshot.multiplyColor != null) {
                restoreColor(cs, access.getMultiplyColor().invoke(form), snapshot.multiplyColor);
            }
            if (snapshot.screenColor != null) {
                restoreColor(cs, access.getScreenColor().invoke(form), snapshot.screenColor);
            }
        }
    }

    /**
     * Synthesizes enabled 4-corner attributes (opacity, drawOrder, multiplyColor, screenColor)
     * across Drawable, Deformer, Part, and Alias keyforms using additive 4-corner interpolation.
     *
     * @param cs prebound keyform call-sites
     * @param undoAdmitter callback admitting SimpleUndo entries into {@code groupUndo}
     * @param targetObjects resolved candidate controllable sources
     * @param param1 first parameter object
     * @param param2 second parameter object
     * @param request auto-blend request
     * @param groupUndo active host GroupUndo
     * @return number of corner keyforms updated
     */
    public static int applyProperty4CornerBlend(
            final CallSites cs,
            final UndoAdmitter undoAdmitter,
            final List<?> targetObjects,
            final Object param1,
            final Object param2,
            final EditorAutoBlend4CornerRequest request,
            final Object groupUndo) {
        final VerifiedMethodCallSite getParamGuid = cs.parameterGuid();
        final Object guid1 = getParamGuid.invoke(param1);
        final Object guid2 = getParamGuid.invoke(param2);
        if (guid1 == null || guid2 == null) {
            return 0;
        }
        final VerifiedMethodCallSite getMinValue = cs.parameterMinValue();
        final VerifiedMethodCallSite getMaxValue = cs.parameterMaxValue();
        final VerifiedMethodCallSite getDefaultValue = cs.parameterDefaultValue();
        final float min1 = (Float) getMinValue.invoke(param1);
        final float max1 = (Float) getMaxValue.invoke(param1);
        final float def1 = (Float) getDefaultValue.invoke(param1);
        final float min2 = (Float) getMinValue.invoke(param2);
        final float max2 = (Float) getMaxValue.invoke(param2);
        final float def2 = (Float) getDefaultValue.invoke(param2);
        final float base1 = request.baseType() == EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM
                ? (min1 + max1) / 2f
                : def1;
        final float base2 = request.baseType() == EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM
                ? (min2 + max2) / 2f
                : def2;

        final float[][] corners = {
            {request.applyTopLeft() ? 1f : 0f, min1, max2},
            {request.applyTopRight() ? 1f : 0f, max1, max2},
            {request.applyBottomLeft() ? 1f : 0f, min1, min2},
            {request.applyBottomRight() ? 1f : 0f, max1, min2}
        };

        final VerifiedMethodCallSite getKeyformGrid = cs.controllableKeyformGrid();
        final VerifiedMethodCallSite getKeyform = cs.controllableKeyform();
        final VerifiedMethodCallSite getKeyformsOnGrid = cs.keyformGridKeyformsOnGrid();
        final VerifiedMethodCallSite getAccessKey = cs.keyformOnGridAccessKey();
        final VerifiedMethodCallSite getFormGuid = cs.keyformOnGridFormGuid();
        final VerifiedMethodCallSite getAccessKeyKeys = cs.keyformGridAccessKeyKeys();
        final VerifiedMethodCallSite getKeyParamGuid = cs.keyOnParameterGuid();
        final VerifiedMethodCallSite getKeyParamValue = cs.keyOnParameterValue();

        int updated = 0;
        for (Object obj : targetObjects) {
            final FormAttributeAccess access = resolveAttributeAccess(cs, obj);
            if (access == null) {
                continue;
            }
            final boolean doOpacity =
                    request.blendOpacity() && access.getOpacity() != null && access.setOpacity() != null;
            final boolean doDrawOrder =
                    request.blendDrawOrder() && access.getDrawOrder() != null && access.setDrawOrder() != null;
            final boolean doMultiply = request.blendMultiplyColor() && access.getMultiplyColor() != null;
            final boolean doScreen = request.blendScreenColor() && access.getScreenColor() != null;
            if (!doOpacity && !doDrawOrder && !doMultiply && !doScreen) {
                continue;
            }

            final Object grid = getKeyformGrid.invoke(obj);
            if (grid == null) {
                continue;
            }
            final Object rawEntries = getKeyformsOnGrid.invoke(grid);
            if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
                continue;
            }
            final Map<Map<Object, Integer>, List<GridCoordinateEntry>> slices = new LinkedHashMap<>();
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                final Object accessKey = getAccessKey.invoke(entry);
                final Object formGuid = getFormGuid.invoke(entry);
                if (accessKey == null || formGuid == null) {
                    continue;
                }
                final Object rawKeys = getAccessKeyKeys.invoke(accessKey);
                if (!(rawKeys instanceof List<?> keys)) {
                    continue;
                }
                Float v1 = null;
                Float v2 = null;
                final Map<Object, Integer> otherSlice = new LinkedHashMap<>();
                for (Object key : keys) {
                    if (key == null) {
                        continue;
                    }
                    final Object kGuid = getKeyParamGuid.invoke(key);
                    final float kVal = (Float) getKeyParamValue.invoke(key);
                    if (Objects.equals(guid1, kGuid)) {
                        v1 = kVal;
                    } else if (Objects.equals(guid2, kGuid)) {
                        v2 = kVal;
                    } else if (kGuid != null) {
                        otherSlice.put(kGuid, Math.round(kVal * 10_000f));
                    }
                }
                if (v1 != null && v2 != null) {
                    slices.computeIfAbsent(otherSlice, ignored -> new ArrayList<>())
                            .add(new GridCoordinateEntry(v1, v2, formGuid));
                }
            }
            for (List<GridCoordinateEntry> slice : slices.values()) {
                final Object centerGuid = findFormGuidAt(slice, base1, base2);
                if (centerGuid == null) {
                    continue;
                }
                final Object centerForm = getKeyform.invoke(obj, centerGuid);
                if (centerForm == null) {
                    continue;
                }
                for (float[] corner : corners) {
                    if (corner[0] == 0f) {
                        continue;
                    }
                    final float c1 = corner[1];
                    final float c2 = corner[2];
                    final Object edge1Guid = findFormGuidAt(slice, c1, base2);
                    final Object edge2Guid = findFormGuidAt(slice, base1, c2);
                    final Object cornerGuid = findFormGuidAt(slice, c1, c2);
                    if (edge1Guid == null || edge2Guid == null || cornerGuid == null) {
                        continue;
                    }
                    final Object edge1Form = getKeyform.invoke(obj, edge1Guid);
                    final Object edge2Form = getKeyform.invoke(obj, edge2Guid);
                    final Object cornerForm = getKeyform.invoke(obj, cornerGuid);
                    if (edge1Form == null || edge2Form == null || cornerForm == null) {
                        continue;
                    }
                    undoAdmitter.admitSimpleUndo(groupUndo, "Auto Blend 4 Corner", cornerForm);
                    if (doOpacity) {
                        blendOpacityCorner(access, centerForm, edge1Form, edge2Form, cornerForm);
                    }
                    if (doDrawOrder) {
                        blendDrawOrderCorner(access, centerForm, edge1Form, edge2Form, cornerForm);
                    }
                    if (doMultiply) {
                        blendColorCorner(
                                cs,
                                access.getMultiplyColor(),
                                "multiplyColor",
                                centerForm,
                                edge1Form,
                                edge2Form,
                                cornerForm);
                    }
                    if (doScreen) {
                        blendColorCorner(
                                cs,
                                access.getScreenColor(),
                                "screenColor",
                                centerForm,
                                edge1Form,
                                edge2Form,
                                cornerForm);
                    }
                    updated++;
                }
            }
        }
        return updated;
    }

    private static void blendOpacityCorner(
            final FormAttributeAccess access,
            final Object centerForm,
            final Object edge1Form,
            final Object edge2Form,
            final Object cornerForm) {
        final float centerOp = (Float) access.getOpacity().invoke(centerForm);
        final float edge1Op = (Float) access.getOpacity().invoke(edge1Form);
        final float edge2Op = (Float) access.getOpacity().invoke(edge2Form);
        final float targetOp = clampUnit(edge1Op + edge2Op - centerOp);
        access.setOpacity().invoke(cornerForm, targetOp);
        final float actualOp = (Float) access.getOpacity().invoke(cornerForm);
        if (Math.abs(actualOp - targetOp) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException(
                    "4-corner opacity readback mismatch: expected=" + targetOp + " actual=" + actualOp);
        }
    }

    private static void blendDrawOrderCorner(
            final FormAttributeAccess access,
            final Object centerForm,
            final Object edge1Form,
            final Object edge2Form,
            final Object cornerForm) {
        final int centerOrder = (Integer) access.getDrawOrder().invoke(centerForm);
        final int edge1Order = (Integer) access.getDrawOrder().invoke(edge1Form);
        final int edge2Order = (Integer) access.getDrawOrder().invoke(edge2Form);
        final int targetOrder =
                Math.max(DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, edge1Order + edge2Order - centerOrder));
        access.setDrawOrder().invoke(cornerForm, targetOrder);
        final int actualOrder = (Integer) access.getDrawOrder().invoke(cornerForm);
        if (actualOrder != targetOrder) {
            throw new IllegalStateException(
                    "4-corner drawOrder readback mismatch: expected=" + targetOrder + " actual=" + actualOrder);
        }
    }

    private static void blendColorCorner(
            final CallSites cs,
            final VerifiedMethodCallSite getColor,
            final String label,
            final Object centerForm,
            final Object edge1Form,
            final Object edge2Form,
            final Object cornerForm) {
        final ColorSnapshot centerColor = snapshotColor(cs, getColor.invoke(centerForm));
        final ColorSnapshot edge1Color = snapshotColor(cs, getColor.invoke(edge1Form));
        final ColorSnapshot edge2Color = snapshotColor(cs, getColor.invoke(edge2Form));
        final Object cornerColorObj = getColor.invoke(cornerForm);
        if (centerColor == null || edge1Color == null || edge2Color == null || cornerColorObj == null) {
            throw new IllegalStateException("Keyform " + label + " object must not be null");
        }
        final float targetR = clampUnit(edge1Color.r() + edge2Color.r() - centerColor.r());
        final float targetG = clampUnit(edge1Color.g() + edge2Color.g() - centerColor.g());
        final float targetB = clampUnit(edge1Color.b() + edge2Color.b() - centerColor.b());
        final float targetA = clampUnit(edge1Color.a() + edge2Color.a() - centerColor.a());
        cs.floatColorSetR().invoke(cornerColorObj, targetR);
        cs.floatColorSetG().invoke(cornerColorObj, targetG);
        cs.floatColorSetB().invoke(cornerColorObj, targetB);
        cs.floatColorSetA().invoke(cornerColorObj, targetA);
        if (cs.floatColorClamp() != null) {
            cs.floatColorClamp().invoke(cornerColorObj);
        }
        final ColorSnapshot actual = snapshotColor(cs, cornerColorObj);
        if (actual == null
                || Math.abs(actual.r() - targetR) > KEY_VALUE_EPSILON
                || Math.abs(actual.g() - targetG) > KEY_VALUE_EPSILON
                || Math.abs(actual.b() - targetB) > KEY_VALUE_EPSILON
                || Math.abs(actual.a() - targetA) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException("4-corner "
                    + label
                    + " readback mismatch: expected=("
                    + targetR
                    + ","
                    + targetG
                    + ","
                    + targetB
                    + ","
                    + targetA
                    + ") actual="
                    + actual);
        }
    }

    private static ColorSnapshot snapshotColor(final CallSites cs, final Object floatColor) {
        if (floatColor == null) {
            return null;
        }
        final float r = (Float) cs.floatColorGetR().invoke(floatColor);
        final float g = (Float) cs.floatColorGetG().invoke(floatColor);
        final float b = (Float) cs.floatColorGetB().invoke(floatColor);
        final float a = (Float) cs.floatColorGetA().invoke(floatColor);
        return new ColorSnapshot(r, g, b, a);
    }

    private static void restoreColor(final CallSites cs, final Object floatColor, final ColorSnapshot snapshot) {
        if (floatColor == null) {
            return;
        }
        cs.floatColorSetR().invoke(floatColor, snapshot.r());
        cs.floatColorSetG().invoke(floatColor, snapshot.g());
        cs.floatColorSetB().invoke(floatColor, snapshot.b());
        cs.floatColorSetA().invoke(floatColor, snapshot.a());
    }

    private static Object findFormGuidAt(
            final List<GridCoordinateEntry> slice, final float target1, final float target2) {
        for (GridCoordinateEntry entry : slice) {
            if (Math.abs(entry.v1() - target1) <= KEY_VALUE_EPSILON
                    && Math.abs(entry.v2() - target2) <= KEY_VALUE_EPSILON) {
                return entry.formGuid();
            }
        }
        return null;
    }

    private static float clampUnit(final float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }
}
