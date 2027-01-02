package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Appearance-global and selection-snapshot readers for topology invalidation checks.
 */
final class EditModelTopologyAppearanceSupport {

    private static final WeakReference<Object>[] EMPTY_WEAK_ARRAY = TopologyAndElisionSupport.newWeakArray(0);

    private EditModelTopologyAppearanceSupport() {}

    private static WeakReference<Object>[] newWeakArray(final int length) {
        return TopologyAndElisionSupport.newWeakArray(length);
    }

    private static <T> WeakReference<T> toWeakRef(final T target) {
        return TopologyAndElisionSupport.toWeakRef(target);
    }

    private static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        return TopologyAndElisionSupport.matchesWeakRef(ref, current);
    }

    static boolean readHighLightDeformerChild(final EditSubtreeHandles h) throws Throwable {
        if (h.devSettingGetHighLightDeformerChild == null) {
            return false;
        }
        final Object devSetting = (Object) h.appSettingGetDev.invokeExact(h.appSettingInstance());
        return devSetting != null && (boolean) h.devSettingGetHighLightDeformerChild.invokeExact(devSetting);
    }

    static boolean readHideSelectedState(final EditSubtreeHandles h) throws Throwable {
        final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
        return canvasSetting != null && (boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting);
    }

    static boolean readMaskWarning(final EditSubtreeHandles h) throws Throwable {
        if (h.appSettingGetGui == null || h.guiSettingGetWarning == null || h.warningIsVisibleMask == null) {
            return false;
        }
        final Object guiSetting = (Object) h.appSettingGetGui.invokeExact(h.appSettingInstance());
        final Object warning = guiSetting == null ? null : (Object) h.guiSettingGetWarning.invokeExact(guiSetting);
        return warning != null && (boolean) h.warningIsVisibleMask.invokeExact(warning);
    }

    static boolean readBlendModeWarning(final EditSubtreeHandles h) throws Throwable {
        if (h.appSettingGetGui == null || h.guiSettingGetWarning == null || h.warningIsBlendMode == null) {
            return false;
        }
        final Object guiSetting = (Object) h.appSettingGetGui.invokeExact(h.appSettingInstance());
        final Object warning = guiSetting == null ? null : (Object) h.guiSettingGetWarning.invokeExact(guiSetting);
        return warning != null && (boolean) h.warningIsBlendMode.invokeExact(warning);
    }

    static int readAppearanceOpacityBits(final Object viewCtx, final EditSubtreeHandles h) throws Throwable {
        if (viewCtx == null
                || !h.modelingViewClass.isInstance(viewCtx)
                || h.modelingViewGetAppearanceSetting == null
                || h.appearanceSettingGetD == null) {
            return 0;
        }
        final Object setting = (Object) h.modelingViewGetAppearanceSetting.invokeExact(viewCtx);
        return setting == null ? 0 : Float.floatToRawIntBits((float) h.appearanceSettingGetD.invokeExact(setting));
    }

    static WeakReference<Object>[] snapshotSelection(final Object updCtx, final EditSubtreeHandles h) throws Throwable {
        if (updCtx == null || h.updCtxGetSelection == null) {
            return EMPTY_WEAK_ARRAY;
        }
        final Object raw = (Object) h.updCtxGetSelection.invokeExact(updCtx);
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return EMPTY_WEAK_ARRAY;
        }
        final int size = list.size();
        final WeakReference<Object>[] copy = newWeakArray(size);
        for (int i = 0; i < size; i++) {
            copy[i] = toWeakRef(list.get(i));
        }
        return copy;
    }

    static boolean selectionMatches(
            final Object updCtx, final EditSubtreeHandles h, final WeakReference<Object>[] expected) throws Throwable {
        if (updCtx == null || h.updCtxGetSelection == null) {
            return expected.length == 0;
        }
        final Object raw = (Object) h.updCtxGetSelection.invokeExact(updCtx);
        if (!(raw instanceof List<?> list)) {
            return expected.length == 0;
        }
        final int size = list.size();
        if (size != expected.length) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!matchesWeakRef(expected[i], list.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Captures a full clean baseline immediately after native {@code updateModel} completes. */
}
