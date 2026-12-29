package dev.turboism.adapter.cubism.command.multikey;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package-private helper for target filtering, keyform resolution, and form property mutation in
 * {@link VerifiedModelingMultiKeyCommandExecutor}.
 */
final class MultiKeyFormSupport {

    static final float KEY_VALUE_EPSILON = 1e-4f;
    private static final int DRAW_ORDER_MIN = 0;
    private static final int DRAW_ORDER_MAX = 1000;

    private MultiKeyFormSupport() {}

    enum MultiKeyFormKind {
        DRAWABLE,
        DEFORMER,
        OFFSCREEN_PART
    }

    record ArtPathTargetKeyform(Object formGuid, Map<Object, Float> parameterValues) {}

    static boolean isSupportedMultiKeyTarget(
            final VerifiedCallSiteBundle bundle, final Object obj, final boolean offscreenPartSupported) {
        if (obj == null) {
            return false;
        }
        if (bundle.bindClass(MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_CLASS)
                        .isInstance(obj)
                || bundle.bindClass(MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_CLASS)
                        .isInstance(obj)
                || bundle.bindClass(MultiKeyCommandAliases.MODELING_WARP_DEFORMER_SOURCE_CLASS)
                        .isInstance(obj)
                || bundle.bindClass(MultiKeyCommandAliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS)
                        .isInstance(obj)) {
            return true;
        }
        if (offscreenPartSupported
                && bundle.bindClass(MultiKeyCommandAliases.MODELING_PART_SOURCE_CLASS)
                        .isInstance(obj)) {
            return Boolean.TRUE.equals(bundle.bind(MultiKeyCommandAliases.MODELING_PART_SOURCE_USE_OFFSCREEN)
                    .invoke(obj));
        }
        return false;
    }

    static Map<Object, List<Float>> resolveParameterFilters(
            final VerifiedCallSiteBundle bundle,
            final Object modelSource,
            final List<EditorEditMultiKeyRequest.ParameterKeySelection> selections,
            final boolean expectNormal) {
        if (selections.isEmpty()) {
            return Map.of();
        }
        final Object rawParams = bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS)
                .invoke(modelSource);
        if (!(rawParams instanceof List<?> availableParams)) {
            return null;
        }
        final VerifiedMethodCallSite parameterId = bundle.bind(MultiKeyCommandAliases.MODELING_PARAMETER_ID);
        final VerifiedMethodCallSite idString = bundle.bind(MultiKeyCommandAliases.MODELING_ID_STRING);
        final VerifiedMethodCallSite kindCheck = bundle.bind(
                expectNormal
                        ? MultiKeyCommandAliases.MODELING_PARAMETER_IS_NORMAL
                        : MultiKeyCommandAliases.MODELING_PARAMETER_IS_MORPH_TARGET);
        final VerifiedMethodCallSite parameterGuid = bundle.bind(MultiKeyCommandAliases.MODELING_PARAMETER_GUID);
        final Map<Object, List<Float>> resolved = new LinkedHashMap<>();
        for (EditorEditMultiKeyRequest.ParameterKeySelection selection : selections) {
            Object found = null;
            for (Object param : availableParams) {
                if (param == null) {
                    continue;
                }
                final Object idObj = parameterId.invoke(param);
                if (idObj != null && selection.parameterId().equals(idString.invoke(idObj))) {
                    found = param;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            if (!Boolean.TRUE.equals(kindCheck.invoke(found))) {
                return null;
            }
            final Object guid = parameterGuid.invoke(found);
            if (guid == null) {
                return null;
            }
            resolved.put(guid, selection.keyValues());
        }
        return resolved;
    }

    static List<Object> resolveMultiKeyTargetForms(
            final VerifiedCallSiteBundle bundle,
            final Object obj,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid,
            final EditorEditMultiKeyRequest.UnfilteredKeyScope unfilteredKeyScope,
            final Object currentParamSet) {
        final boolean hasNormal = !normalFilterByGuid.isEmpty();
        final boolean hasMorph = !morphFilterByGuid.isEmpty();
        if (!hasNormal && !hasMorph) {
            if (unfilteredKeyScope == EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS) {
                final Object rawForms = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORMS)
                        .invoke(obj);
                if (!(rawForms instanceof List<?> forms)) {
                    return List.of();
                }
                final List<Object> result = new ArrayList<>(forms.size());
                for (Object form : forms) {
                    if (form != null) {
                        result.add(form);
                    }
                }
                return result;
            }
            final List<Object> guids = new ArrayList<>();
            if (currentParamSet != null) {
                final Object grid = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM_GRID)
                        .invoke(obj);
                if (grid != null) {
                    final Object onGrid = bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_FIND_KEYFORM)
                            .invoke(grid, currentParamSet);
                    if (onGrid != null) {
                        final Object formGuid = bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_FORM_GUID)
                                .invoke(onGrid);
                        if (formGuid != null) {
                            guids.add(formGuid);
                        }
                    }
                }
                final Object morphUtils = bundle.bindStaticField(
                                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_INSTANCE)
                        .readStatic();
                final Object rawActiveMorphs = bundle.bind(
                                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST)
                        .invoke(morphUtils, obj, currentParamSet);
                if (rawActiveMorphs instanceof List<?> activeMorphs) {
                    final VerifiedMethodCallSite getMtGuid =
                            bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEYFORM_GUID);
                    for (Object mt : activeMorphs) {
                        if (mt != null) {
                            final Object formGuid = getMtGuid.invoke(mt);
                            if (formGuid != null && !guids.contains(formGuid)) {
                                guids.add(formGuid);
                            }
                        }
                    }
                }
            }
            return resolveFormsByGuids(bundle, obj, guids);
        }

        final List<Object> matchedGuids = new ArrayList<>();
        if (hasNormal) {
            final List<ArtPathTargetKeyform> normalMatches = matchNormalGridKeyforms(bundle, obj, normalFilterByGuid);
            for (ArtPathTargetKeyform match : normalMatches) {
                if (!matchedGuids.contains(match.formGuid())) {
                    matchedGuids.add(match.formGuid());
                }
            }
        }
        if (hasMorph) {
            final List<ArtPathTargetKeyform> morphMatches = matchMorphTargetKeyforms(bundle, obj, morphFilterByGuid);
            for (ArtPathTargetKeyform match : morphMatches) {
                if (!matchedGuids.contains(match.formGuid())) {
                    matchedGuids.add(match.formGuid());
                }
            }
        }
        return resolveFormsByGuids(bundle, obj, matchedGuids);
    }

    private static List<Object> resolveFormsByGuids(
            final VerifiedCallSiteBundle bundle, final Object obj, final List<Object> guids) {
        if (guids.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getKeyform = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM);
        final List<Object> forms = new ArrayList<>(guids.size());
        for (Object guid : guids) {
            final Object form = getKeyform.invoke(obj, guid);
            if (form != null) {
                forms.add(form);
            }
        }
        return forms;
    }

    static List<ArtPathTargetKeyform> matchNormalGridKeyforms(
            final VerifiedCallSiteBundle bundle, final Object obj, final Map<Object, List<Float>> normalFilterByGuid) {
        if (normalFilterByGuid.isEmpty()) {
            return List.of();
        }
        final Object grid = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM_GRID)
                .invoke(obj);
        if (grid == null) {
            return List.of();
        }
        final Object rawEntries = bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID)
                .invoke(grid);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getAccessKey =
                bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY);
        final VerifiedMethodCallSite getFormGuid =
                bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_FORM_GUID);
        final VerifiedMethodCallSite getKeys =
                bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS);
        final VerifiedMethodCallSite getKeyGuid = bundle.bind(MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_GUID);
        final VerifiedMethodCallSite getKeyValue = bundle.bind(MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_VALUE);

        final List<ArtPathTargetKeyform> matches = new ArrayList<>();
        for (Object entry : entries) {
            if (entry == null) {
                continue;
            }
            final Object accessKey = getAccessKey.invoke(entry);
            final Object formGuid = getFormGuid.invoke(entry);
            if (accessKey == null || formGuid == null) {
                continue;
            }
            final Object rawKeys = getKeys.invoke(accessKey);
            if (!(rawKeys instanceof List<?> keys) || keys.isEmpty()) {
                continue;
            }
            boolean allMatched = true;
            final Map<Object, Float> coords = new LinkedHashMap<>();
            for (Object key : keys) {
                if (key == null) {
                    continue;
                }
                final Object kGuid = getKeyGuid.invoke(key);
                final float kVal = (Float) getKeyValue.invoke(key);
                final List<Float> allowed = normalFilterByGuid.get(kGuid);
                if (allowed == null || !matchesAnyKeyValue(allowed, kVal)) {
                    allMatched = false;
                    break;
                }
                coords.put(kGuid, kVal);
            }
            if (allMatched && !coords.isEmpty()) {
                matches.add(new ArtPathTargetKeyform(formGuid, coords));
            }
        }
        return matches;
    }

    static List<ArtPathTargetKeyform> matchMorphTargetKeyforms(
            final VerifiedCallSiteBundle bundle, final Object obj, final Map<Object, List<Float>> morphFilterByGuid) {
        if (morphFilterByGuid.isEmpty()) {
            return List.of();
        }
        final Object morphSet = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET)
                .invoke(obj);
        if (morphSet == null) {
            return List.of();
        }
        final VerifiedMethodCallSite listForParam =
                bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER);
        final VerifiedMethodCallSite getKeyValue = bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEY_VALUE);
        final VerifiedMethodCallSite getFormGuid =
                bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEYFORM_GUID);

        final List<ArtPathTargetKeyform> matches = new ArrayList<>();
        for (Map.Entry<Object, List<Float>> entry : morphFilterByGuid.entrySet()) {
            final Object paramGuid = entry.getKey();
            final List<Float> allowedValues = entry.getValue();
            final Object rawMorphs = listForParam.invoke(morphSet, paramGuid);
            if (!(rawMorphs instanceof List<?> morphs)) {
                continue;
            }
            for (Object mt : morphs) {
                if (mt == null) {
                    continue;
                }
                final Float boxedKeyVal = (Float) getKeyValue.invoke(mt);
                if (boxedKeyVal == null) {
                    continue;
                }
                final float keyVal = boxedKeyVal;
                if (matchesAnyKeyValue(allowedValues, keyVal)) {
                    final Object formGuid = getFormGuid.invoke(mt);
                    if (formGuid != null) {
                        matches.add(new ArtPathTargetKeyform(formGuid, Map.of(paramGuid, keyVal)));
                    }
                }
            }
        }
        return matches;
    }

    static boolean matchesAnyKeyValue(final List<Float> allowedValues, final float candidate) {
        for (Float allowed : allowedValues) {
            if (allowed != null && Math.abs(allowed - candidate) <= KEY_VALUE_EPSILON) {
                return true;
            }
        }
        return false;
    }

    static void applyMultiKeyOpacity(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final float value,
            final EditorEditMultiKeyRequest.MultiKeyValueMode mode) {
        final String getterAlias =
                switch (kind) {
                    case DRAWABLE -> MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_OPACITY;
                    case DEFORMER -> MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_OPACITY;
                    case OFFSCREEN_PART -> MultiKeyCommandAliases.MODELING_PART_FORM_GET_OPACITY;
                };
        final String setterAlias =
                switch (kind) {
                    case DRAWABLE -> MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_SET_OPACITY;
                    case DEFORMER -> MultiKeyCommandAliases.MODELING_DEFORMER_FORM_SET_OPACITY;
                    case OFFSCREEN_PART -> MultiKeyCommandAliases.MODELING_PART_FORM_SET_OPACITY;
                };
        final VerifiedMethodCallSite getter = bundle.bind(getterAlias);
        final VerifiedMethodCallSite setter = bundle.bind(setterAlias);
        final float targetOpacity = mode == EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE
                ? clampFloat(((Float) getter.invoke(form)) + value, 0.0f, 1.0f)
                : clampFloat(value, 0.0f, 1.0f);
        setter.invoke(form, targetOpacity);
        final float actualOpacity = (Float) getter.invoke(form);
        if (Math.abs(actualOpacity - targetOpacity) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException(
                    "Opacity readback mismatch: expected=" + targetOpacity + " actual=" + actualOpacity);
        }
    }

    static void applyMultiKeyDrawOrder(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final int value,
            final EditorEditMultiKeyRequest.MultiKeyValueMode mode) {
        final String getterAlias = kind == MultiKeyFormKind.OFFSCREEN_PART
                ? MultiKeyCommandAliases.MODELING_PART_FORM_GET_DRAW_ORDER
                : MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER;
        final String setterAlias = kind == MultiKeyFormKind.OFFSCREEN_PART
                ? MultiKeyCommandAliases.MODELING_PART_FORM_SET_DRAW_ORDER
                : MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER;
        final VerifiedMethodCallSite getter = bundle.bind(getterAlias);
        final VerifiedMethodCallSite setter = bundle.bind(setterAlias);
        final int targetOrder = mode == EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE
                ? Math.max(DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, ((Integer) getter.invoke(form)) + value))
                : Math.max(DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, value));
        setter.invoke(form, targetOrder);
        final int actualOrder = (Integer) getter.invoke(form);
        if (actualOrder != targetOrder) {
            throw new IllegalStateException(
                    "DrawOrder readback mismatch: expected=" + targetOrder + " actual=" + actualOrder);
        }
    }

    static void applyMultiKeyColor(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final boolean isMultiply,
            final EditorEditMultiKeyRequest.MultiKeyColor target,
            final EditorEditMultiKeyRequest.MultiKeyColorBlendMode mode) {
        final String colorGetterAlias =
                switch (kind) {
                    case DRAWABLE ->
                        isMultiply
                                ? MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR
                                : MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR;
                    case DEFORMER ->
                        isMultiply
                                ? MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR
                                : MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR;
                    case OFFSCREEN_PART ->
                        isMultiply
                                ? MultiKeyCommandAliases.MODELING_PART_FORM_GET_MULTIPLY_COLOR
                                : MultiKeyCommandAliases.MODELING_PART_FORM_GET_SCREEN_COLOR;
                };
        final Object floatColor = bundle.bind(colorGetterAlias).invoke(form);
        if (floatColor == null) {
            throw new IllegalStateException("Keyform color object must not be null");
        }
        final VerifiedMethodCallSite getR = bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_R);
        final VerifiedMethodCallSite getG = bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_G);
        final VerifiedMethodCallSite getB = bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_B);
        final float curR = (Float) getR.invoke(floatColor);
        final float curG = (Float) getG.invoke(floatColor);
        final float curB = (Float) getB.invoke(floatColor);
        final float nextR = blendChannel(curR, target.red(), mode);
        final float nextG = blendChannel(curG, target.green(), mode);
        final float nextB = blendChannel(curB, target.blue(), mode);
        bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_R).invoke(floatColor, nextR);
        bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_G).invoke(floatColor, nextG);
        bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_B).invoke(floatColor, nextB);
        if (mode == EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE) {
            bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_A).invoke(floatColor, 1.0f);
        }
        bundle.bind(MultiKeyCommandAliases.MODELING_FLOAT_COLOR_CLAMP).invoke(floatColor);
        final float actualR = (Float) getR.invoke(floatColor);
        final float actualG = (Float) getG.invoke(floatColor);
        final float actualB = (Float) getB.invoke(floatColor);
        if (Math.abs(actualR - nextR) > KEY_VALUE_EPSILON
                || Math.abs(actualG - nextG) > KEY_VALUE_EPSILON
                || Math.abs(actualB - nextB) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException("Color readback mismatch: expected=("
                    + nextR
                    + ","
                    + nextG
                    + ","
                    + nextB
                    + ") actual=("
                    + actualR
                    + ","
                    + actualG
                    + ","
                    + actualB
                    + ")");
        }
    }

    private static float blendChannel(
            final float cur, final float target, final EditorEditMultiKeyRequest.MultiKeyColorBlendMode mode) {
        return switch (mode) {
            case REPLACE -> clampFloat(target, 0.0f, 1.0f);
            case MULTIPLY -> clampFloat(cur * target, 0.0f, 1.0f);
            case SCREEN -> clampFloat(cur + target - cur * target, 0.0f, 1.0f);
        };
    }

    private static float clampFloat(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }
}
