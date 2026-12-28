package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Snapshot of an Editor object's BlendShape extended interpolation settings and generated cache
 * fingerprint, used to verify pre-mutation stability, settings preservation, and Undo rollback
 * across ArtMesh and Deformer morph writes.
 *
 * @param present whether present is enabled
 * @param enabled whether enabled is enabled
 * @param containsIllegal whether contains illegal is enabled
 * @param settings the settings
 * @param cacheFormCount the cache form count
 * @param cacheFingerprint the cache fingerprint
 */
public record EditorExtendedMorphSnapshot(
        boolean present,
        boolean enabled,
        boolean containsIllegal,
        Map<String, Setting> settings,
        int cacheFormCount,
        long cacheFingerprint) {

    /** Internal adapter constant for absent. */
    public static final EditorExtendedMorphSnapshot ABSENT =
            new EditorExtendedMorphSnapshot(false, false, false, Map.of(), 0, 0L);

    private static final Set<String> SNAPSHOT_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.extended-interpolation.class",
            "cubism.editor-model.extended-interpolation.morph-forms",
            "cubism.editor-model.extended-morph-set.enabled",
            "cubism.editor-model.extended-morph-set.contains-illegal",
            "cubism.editor-model.extended-morph-set.setting",
            "cubism.editor-model.extended-morph-setting.type",
            "cubism.editor-model.extended-morph-setting.insert-count",
            "cubism.editor-model.extended-morph-setting.scale",
            "cubism.editor-model.extended-morph-setting.illegal",
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.parameter-guid",
            "cubism.editor-model.guid.value");

    /**
     * Extended morph interpolation setting on the active editor adapter.
     *
     * @param typeName type name
     * @param insertPointCount insert point count
     * @param scale scale
     * @param illegal illegal
     */
    public record Setting(String typeName, int insertPointCount, float scale, boolean illegal) {
        boolean configEquals(final Setting other) {
            return other != null
                    && Objects.equals(typeName, other.typeName)
                    && insertPointCount == other.insertPointCount
                    && Float.floatToIntBits(scale) == Float.floatToIntBits(other.scale);
        }
    }

    /**
     * Creates a new editor extended morph snapshot instance.
     *
     * @param present present
     * @param enabled enabled
     * @param containsIllegal contains illegal
     * @param settings settings
     * @param cacheFormCount cache form count
     * @param cacheFingerprint cache fingerprint
     */
    public EditorExtendedMorphSnapshot {
        settings = Map.copyOf(settings);
    }

    /**
     * Performs settings equal on the active editor adapter.
     *
     * @param other other
     * @return settings equal result
     */
    public boolean settingsEqual(final EditorExtendedMorphSnapshot other) {
        if (other == null || present != other.present || settings.size() != other.settings.size()) {
            return false;
        }
        for (final var entry : settings.entrySet()) {
            if (!entry.getValue().configEquals(other.settings.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Performs capture on the active editor adapter.
     *
     * @param resolver resolver
     * @param source source
     * @param extendedMorphSet extended morph set
     * @return capture result
     */
    public static EditorExtendedMorphSnapshot capture(
            final VerifiedMemberResolver resolver, final Object source, final Object extendedMorphSet) {
        if (extendedMorphSet == null) {
            return ABSENT;
        }
        if (!resolver.authorizesFeature(
                EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterInterpolationSelectorContract.READ_CAPABILITY_ID,
                SNAPSHOT_ALIASES)) {
            return new EditorExtendedMorphSnapshot(
                    true, false, false, Map.of(), 0, System.identityHashCode(extendedMorphSet));
        }
        return EditorObjectCallSites.withHandles(resolver, handles -> {
            final boolean enabled = Boolean.TRUE.equals(
                    handles.invoke("cubism.editor-model.extended-morph-set.enabled", extendedMorphSet));
            final boolean containsIllegal = Boolean.TRUE.equals(
                    handles.invoke("cubism.editor-model.extended-morph-set.contains-illegal", extendedMorphSet));
            final Map<String, Setting> capturedSettings = new LinkedHashMap<>();
            final Object targetSet =
                    handles.invoke("cubism.editor-model.parameter-controllable.morph-target-set", source);
            if (targetSet != null) {
                final Object rawTargets =
                        handles.invoke("cubism.editor-model.morph-target-set.morph-targets", targetSet);
                if (rawTargets instanceof List<?> targets) {
                    final Map<String, Object> distinctParamGuids = new LinkedHashMap<>();
                    for (final Object target : targets) {
                        final Object pGuid = handles.invoke("cubism.editor-model.morph-target.parameter-guid", target);
                        if (pGuid != null) {
                            final Object guidVal = handles.invoke("cubism.editor-model.guid.value", pGuid);
                            if (guidVal instanceof String text) {
                                distinctParamGuids.putIfAbsent(text, pGuid);
                            }
                        }
                    }
                    for (final var entry : distinctParamGuids.entrySet()) {
                        final Object setting = handles.invoke(
                                "cubism.editor-model.extended-morph-set.setting", extendedMorphSet, entry.getValue());
                        if (setting != null) {
                            final Object type =
                                    handles.invoke("cubism.editor-model.extended-morph-setting.type", setting);
                            final int insertCount = ((Number) handles.invoke(
                                            "cubism.editor-model.extended-morph-setting.insert-count", setting))
                                    .intValue();
                            final float scale = ((Number)
                                            handles.invoke("cubism.editor-model.extended-morph-setting.scale", setting))
                                    .floatValue();
                            final boolean illegal = Boolean.TRUE.equals(
                                    handles.invoke("cubism.editor-model.extended-morph-setting.illegal", setting));
                            capturedSettings.put(
                                    entry.getKey(), new Setting(String.valueOf(type), insertCount, scale, illegal));
                        }
                    }
                }
            }
            int cacheFormCount = 0;
            long fingerprint = 0x9E3779B97F4A7C15L;
            fingerprint = mix(fingerprint ^ (enabled ? 1L : 0L));
            fingerprint = mix(fingerprint ^ (containsIllegal ? 1L : 0L));
            final Object extension = findExtension(handles, source);
            if (extension != null) {
                final Object rawMorphForms =
                        handles.invoke("cubism.editor-model.extended-interpolation.morph-forms", extension);
                if (rawMorphForms instanceof List<?> morphForms) {
                    cacheFormCount = morphForms.size();
                    fingerprint = mix(fingerprint ^ cacheFormCount);
                    for (final Object form : morphForms) {
                        fingerprint = mix(fingerprint ^ System.identityHashCode(form));
                    }
                }
            }
            return new EditorExtendedMorphSnapshot(
                    true, enabled, containsIllegal, capturedSettings, cacheFormCount, fingerprint);
        });
    }

    private static Object findExtension(final EditorObjectCallSites handles, final Object source) {
        final Object raw = handles.invoke("cubism.editor-model.parameter-controllable-source.extensions", source);
        if (!(raw instanceof List<?> extensions)) {
            return null;
        }
        for (final Object ext : extensions) {
            if (ext != null && handles.isInstance("cubism.editor-model.extended-interpolation.class", ext)) {
                return ext;
            }
        }
        return null;
    }

    private static long mix(long value) {
        value += 0x9E3779B97F4A7C15L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
