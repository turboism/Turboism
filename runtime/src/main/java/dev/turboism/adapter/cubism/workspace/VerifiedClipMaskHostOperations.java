package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.ClipmaskAliases;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.ClipMaskTargetKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Clip-mask HostOperations backed only by the exact verified selector slice. */
public final class VerifiedClipMaskHostOperations implements ClipMaskReadAdapter.HostOperations {

    private static final Set<String> METHOD_ALIASES_USED = Set.of(
            ClipmaskAliases.APP_CONTROLLER_INSTANCE,
            ClipmaskAliases.APP_CONTROLLER_CURRENT_DOCUMENT,
            ClipmaskAliases.MODELING_DOCUMENT_MODEL_SOURCE,
            ClipmaskAliases.MODEL_SOURCE_ALL_ART_MESHES,
            ClipmaskAliases.MODEL_SOURCE_ALL_ART_PATHS,
            ClipmaskAliases.DRAWABLE_SOURCE_GUID,
            ClipmaskAliases.DRAWABLE_SOURCE_CLIP_GUID_LIST,
            ClipmaskAliases.DRAWABLE_SOURCE_INVERT_CLIPPING_MASK,
            ClipmaskAliases.GUID_VALUE);
    private static final Set<String> CLASS_ALIASES_REQUIRED = Set.of(
            ClipmaskAliases.APP_CONTROLLER_CLASS,
            ClipmaskAliases.DOCUMENT_CLASS,
            ClipmaskAliases.MODELING_DOCUMENT_CLASS,
            ClipmaskAliases.MODEL_SOURCE_CLASS,
            ClipmaskAliases.ART_MESH_SOURCE_CLASS,
            ClipmaskAliases.ART_PATH_SOURCE_CLASS,
            ClipmaskAliases.DRAWABLE_SOURCE_CLASS,
            ClipmaskAliases.DRAWABLE_GUID_CLASS,
            ClipmaskAliases.GUID_CLASS);

    /** Additive 5.3.00+ aliases required for offscreen Part clip-mask traversal. */
    public static final Set<String> OFFSCREEN_PART_ALIASES = Set.of(
            ClipmaskAliases.MODEL_SOURCE_ALL_PARTS,
            ClipmaskAliases.PART_SOURCE_CLASS,
            ClipmaskAliases.PART_SOURCE_GUID,
            ClipmaskAliases.PART_SOURCE_USE_OFFSCREEN,
            ClipmaskAliases.PART_SOURCE_CLIP_GUID_LIST,
            ClipmaskAliases.PART_SOURCE_INVERT_CLIPPING_MASK,
            ClipmaskAliases.PART_GUID_CLASS);

    /** Additive 5.3.00+ aliases required for offscreen Alias clip-mask traversal. */
    public static final Set<String> OFFSCREEN_ALIAS_ALIASES = Set.of(
            ClipmaskAliases.MODEL_SOURCE_ALL_ALIASES,
            ClipmaskAliases.ALIAS_SOURCE_CLASS,
            ClipmaskAliases.ALIAS_SOURCE_GUID,
            ClipmaskAliases.ALIAS_SOURCE_USE_OFFSCREEN,
            ClipmaskAliases.ALIAS_SOURCE_CLIP_GUID_LIST,
            ClipmaskAliases.ALIAS_SOURCE_INVERT_CLIPPING_MASK,
            ClipmaskAliases.ALIAS_GUID_CLASS);

    /** Aliases independently required by this implementation, not copied from its trust manifest. */
    public static final Set<String> REQUIRED_ALIASES = requiredAliases();

    private static Set<String> requiredAliases() {
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(METHOD_ALIASES_USED);
        aliases.addAll(CLASS_ALIASES_REQUIRED);
        return Set.copyOf(aliases);
    }

    /**
     * Exact method aliases invoked by this implementation.
     *
     * @return the method aliases used
     */
    public static Set<String> methodAliasesUsed() {
        return METHOD_ALIASES_USED;
    }

    /**
     * Exact class aliases used for runtime type validation by this implementation.
     *
     * @return the class aliases used
     */
    public static Set<String> classAliasesUsed() {
        return CLASS_ALIASES_REQUIRED;
    }

    private final VerifiedMemberResolver resolver;
    private final String hostVersion;

    /**
     * Creates a new {@code VerifiedClipMaskHostOperations} instance.
     *
     * @param resolver the resolver
     * @param hostVersion the host version
     */
    public VerifiedClipMaskHostOperations(final VerifiedMemberResolver resolver, final String hostVersion) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.hostVersion = Requirements.text(hostVersion, "hostVersion");
    }

    @Override
    public String hostVersion() {
        return hostVersion;
    }

    @Override
    public boolean supportsClipMaskRead() {
        return !resolver.unavailableCapabilities().contains(ClipMaskReadAdapter.CAPABILITY_ID);
    }

    @Override
    public List<ClipMaskSnapshot> clipMasks() {
        try {
            final Object appController = resolver.invokeStatic(ClipmaskAliases.APP_CONTROLLER_INSTANCE);
            if (appController == null) {
                return List.of();
            }
            requireInstance(ClipmaskAliases.APP_CONTROLLER_CLASS, appController);
            final Object document = resolver.invoke(ClipmaskAliases.APP_CONTROLLER_CURRENT_DOCUMENT, appController);
            if (document == null) {
                return List.of();
            }
            requireInstance(ClipmaskAliases.DOCUMENT_CLASS, document);
            if (!resolver.isInstance(ClipmaskAliases.MODELING_DOCUMENT_CLASS, document)) {
                return List.of();
            }
            final Object modelSource = resolver.invoke(ClipmaskAliases.MODELING_DOCUMENT_MODEL_SOURCE, document);
            if (modelSource == null) {
                return List.of();
            }
            requireInstance(ClipmaskAliases.MODEL_SOURCE_CLASS, modelSource);

            final List<ClipMaskSnapshot> snapshots = new ArrayList<>();
            collectDrawableTargets(
                    modelSource,
                    ClipmaskAliases.MODEL_SOURCE_ALL_ART_MESHES,
                    ClipmaskAliases.ART_MESH_SOURCE_CLASS,
                    ClipMaskTargetKind.ART_MESH,
                    snapshots);
            collectDrawableTargets(
                    modelSource,
                    ClipmaskAliases.MODEL_SOURCE_ALL_ART_PATHS,
                    ClipmaskAliases.ART_PATH_SOURCE_CLASS,
                    ClipMaskTargetKind.ART_PATH,
                    snapshots);
            if (resolver.authorizesFeature(
                    ClipMaskReadAdapter.ADAPTER_SLICE_ID, ClipMaskReadAdapter.CAPABILITY_ID, OFFSCREEN_PART_ALIASES)) {
                collectOffscreenTargets(
                        modelSource,
                        ClipmaskAliases.MODEL_SOURCE_ALL_PARTS,
                        ClipmaskAliases.PART_SOURCE_CLASS,
                        ClipmaskAliases.PART_SOURCE_USE_OFFSCREEN,
                        ClipmaskAliases.PART_SOURCE_CLIP_GUID_LIST,
                        ClipmaskAliases.PART_SOURCE_GUID,
                        ClipmaskAliases.PART_GUID_CLASS,
                        ClipmaskAliases.PART_SOURCE_INVERT_CLIPPING_MASK,
                        ClipMaskTargetKind.PART,
                        snapshots);
            }
            if (resolver.authorizesFeature(
                    ClipMaskReadAdapter.ADAPTER_SLICE_ID, ClipMaskReadAdapter.CAPABILITY_ID, OFFSCREEN_ALIAS_ALIASES)) {
                collectOffscreenTargets(
                        modelSource,
                        ClipmaskAliases.MODEL_SOURCE_ALL_ALIASES,
                        ClipmaskAliases.ALIAS_SOURCE_CLASS,
                        ClipmaskAliases.ALIAS_SOURCE_USE_OFFSCREEN,
                        ClipmaskAliases.ALIAS_SOURCE_CLIP_GUID_LIST,
                        ClipmaskAliases.ALIAS_SOURCE_GUID,
                        ClipmaskAliases.ALIAS_GUID_CLASS,
                        ClipmaskAliases.ALIAS_SOURCE_INVERT_CLIPPING_MASK,
                        ClipMaskTargetKind.ALIAS,
                        snapshots);
            }
            return List.copyOf(snapshots);
        } catch (AdapterHostException exception) {
            throw exception;
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw mappingFailure();
            }
            throw validationFailure();
        } catch (RuntimeException exception) {
            throw validationFailure();
        }
    }

    private void collectDrawableTargets(
            final Object modelSource,
            final String listAlias,
            final String elementClassAlias,
            final ClipMaskTargetKind targetKind,
            final List<ClipMaskSnapshot> snapshots) {
        final Object rawItems = resolver.invoke(listAlias, modelSource);
        if (rawItems == null) {
            return;
        }
        if (!(rawItems instanceof Iterable<?> items)) {
            throw validationFailure();
        }
        for (Object item : items) {
            requireInstance(elementClassAlias, item);
            requireInstance(ClipmaskAliases.DRAWABLE_SOURCE_CLASS, item);
            final Object rawClipList = resolver.invoke(ClipmaskAliases.DRAWABLE_SOURCE_CLIP_GUID_LIST, item);
            if (!(rawClipList instanceof Iterable<?> clipGuids)) {
                throw validationFailure();
            }
            final List<String> orderedMaskIds = guidValues(clipGuids);
            if (orderedMaskIds.isEmpty()) {
                continue;
            }
            final String targetId = guidValue(
                    resolver.invoke(ClipmaskAliases.DRAWABLE_SOURCE_GUID, item), ClipmaskAliases.DRAWABLE_GUID_CLASS);
            final Object rawInverted = resolver.invoke(ClipmaskAliases.DRAWABLE_SOURCE_INVERT_CLIPPING_MASK, item);
            if (!(rawInverted instanceof Boolean inverted)) {
                throw validationFailure();
            }
            snapshots.add(new ClipMaskSnapshot(targetId, orderedMaskIds, inverted, targetKind));
        }
    }

    private void collectOffscreenTargets(
            final Object modelSource,
            final String listAlias,
            final String elementClassAlias,
            final String useOffscreenAlias,
            final String clipGuidListAlias,
            final String guidAlias,
            final String guidClassAlias,
            final String invertAlias,
            final ClipMaskTargetKind targetKind,
            final List<ClipMaskSnapshot> snapshots) {
        final Object rawItems = resolver.invoke(listAlias, modelSource);
        if (rawItems == null) {
            return;
        }
        if (!(rawItems instanceof Iterable<?> items)) {
            throw validationFailure();
        }
        for (Object item : items) {
            requireInstance(elementClassAlias, item);
            final Object rawOffscreen = resolver.invoke(useOffscreenAlias, item);
            if (!(rawOffscreen instanceof Boolean useOffscreen)) {
                throw validationFailure();
            }
            if (!useOffscreen) {
                continue;
            }
            final Object rawClipList = resolver.invoke(clipGuidListAlias, item);
            if (!(rawClipList instanceof Iterable<?> clipGuids)) {
                throw validationFailure();
            }
            final List<String> orderedMaskIds = guidValues(clipGuids);
            if (orderedMaskIds.isEmpty()) {
                continue;
            }
            final String targetId = guidValue(resolver.invoke(guidAlias, item), guidClassAlias);
            final Object rawInverted = resolver.invoke(invertAlias, item);
            if (!(rawInverted instanceof Boolean inverted)) {
                throw validationFailure();
            }
            snapshots.add(new ClipMaskSnapshot(targetId, orderedMaskIds, inverted, targetKind));
        }
    }

    private List<String> guidValues(final Iterable<?> rawGuids) {
        final List<String> values = new ArrayList<>();
        for (Object rawGuid : rawGuids) {
            values.add(guidValue(rawGuid, ClipmaskAliases.DRAWABLE_GUID_CLASS));
        }
        return List.copyOf(values);
    }

    private String guidValue(final Object guidObject, final String expectedGuidClassAlias) {
        requireInstance(expectedGuidClassAlias, guidObject);
        requireInstance(ClipmaskAliases.GUID_CLASS, guidObject);
        final Object value = resolver.invoke(ClipmaskAliases.GUID_VALUE, guidObject);
        if (!(value instanceof String text) || text.isBlank()) {
            throw validationFailure();
        }
        return text;
    }

    private void requireInstance(final String alias, final Object value) {
        if (value == null || !resolver.isInstance(alias, value)) {
            throw validationFailure();
        }
    }

    private static AdapterHostException mappingFailure() {
        return new AdapterHostException(
                SafeModeDiagnostic.Code.MAPPING_NOT_VERIFIED,
                ClipMaskReadAdapter.CAPABILITY_ID,
                "Verified clip-mask selector could not be resolved at runtime.");
    }

    private static AdapterHostException validationFailure() {
        return new AdapterHostException(
                SafeModeDiagnostic.Code.VALIDATION_FAILURE,
                ClipMaskReadAdapter.CAPABILITY_ID,
                "Clip-mask host data could not be converted safely.");
    }
}
