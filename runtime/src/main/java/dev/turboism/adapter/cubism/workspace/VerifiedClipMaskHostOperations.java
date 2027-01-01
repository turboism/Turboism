package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.ClipmaskAliases;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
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
    private final Object callSitesLock = new Object();
    private volatile GeneratedClipMaskCallSites callSites;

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

    private GeneratedClipMaskCallSites callSites() {
        GeneratedClipMaskCallSites bound = this.callSites;
        if (bound == null) {
            synchronized (callSitesLock) {
                bound = this.callSites;
                if (bound == null) {
                    bound = GeneratedClipMaskCallSites.bind(resolver);
                    this.callSites = bound;
                }
            }
        }
        return bound;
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
            final GeneratedClipMaskCallSites sites = callSites();
            final Object appController = sites.appControllerInstance().invokeStatic();
            if (appController == null) {
                return List.of();
            }
            requireInstance(sites.appControllerClass(), appController);
            final Object document = sites.appControllerCurrentDocument().invoke(appController);
            if (document == null) {
                return List.of();
            }
            requireInstance(sites.documentClass(), document);
            if (!sites.modelingDocumentClass().isInstance(document)) {
                return List.of();
            }
            final Object modelSource = sites.modelingDocumentModelSource().invoke(document);
            if (modelSource == null) {
                return List.of();
            }
            requireInstance(sites.modelSourceClass(), modelSource);

            final List<ClipMaskSnapshot> snapshots = new ArrayList<>();
            collectDrawableTargets(
                    sites,
                    modelSource,
                    sites.modelSourceAllArtMeshes(),
                    sites.artMeshSourceClass(),
                    ClipMaskTargetKind.ART_MESH,
                    snapshots);
            collectDrawableTargets(
                    sites,
                    modelSource,
                    sites.modelSourceAllArtPaths(),
                    sites.artPathSourceClass(),
                    ClipMaskTargetKind.ART_PATH,
                    snapshots);
            if (resolver.authorizesFeature(
                    ClipMaskReadAdapter.ADAPTER_SLICE_ID, ClipMaskReadAdapter.CAPABILITY_ID, OFFSCREEN_PART_ALIASES)) {
                collectOffscreenTargets(
                        sites,
                        modelSource,
                        sites.modelSourceAllParts(),
                        sites.partSourceClass(),
                        sites.partSourceUseOffscreen(),
                        sites.partSourceClipGuidList(),
                        sites.partSourceGuid(),
                        sites.partGuidClass(),
                        sites.partSourceInvertClippingMask(),
                        ClipMaskTargetKind.PART,
                        snapshots);
            }
            if (resolver.authorizesFeature(
                    ClipMaskReadAdapter.ADAPTER_SLICE_ID, ClipMaskReadAdapter.CAPABILITY_ID, OFFSCREEN_ALIAS_ALIASES)) {
                collectOffscreenTargets(
                        sites,
                        modelSource,
                        sites.modelSourceAllAliases(),
                        sites.aliasSourceClass(),
                        sites.aliasSourceUseOffscreen(),
                        sites.aliasSourceClipGuidList(),
                        sites.aliasSourceGuid(),
                        sites.aliasGuidClass(),
                        sites.aliasSourceInvertClippingMask(),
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
            final GeneratedClipMaskCallSites sites,
            final Object modelSource,
            final VerifiedMethodCallSite listCallSite,
            final VerifiedClassCheck elementClassCheck,
            final ClipMaskTargetKind targetKind,
            final List<ClipMaskSnapshot> snapshots) {
        final Object rawItems = listCallSite.invoke(modelSource);
        if (rawItems == null) {
            return;
        }
        if (!(rawItems instanceof Iterable<?> items)) {
            throw validationFailure();
        }
        final VerifiedClassCheck drawableSourceClass = sites.drawableSourceClass();
        final VerifiedMethodCallSite clipGuidListSite = sites.drawableSourceClipGuidList();
        final VerifiedMethodCallSite guidSite = sites.drawableSourceGuid();
        final VerifiedClassCheck drawableGuidClass = sites.drawableGuidClass();
        final VerifiedMethodCallSite invertSite = sites.drawableSourceInvertClippingMask();
        for (Object item : items) {
            requireInstance(elementClassCheck, item);
            requireInstance(drawableSourceClass, item);
            final Object rawClipList = clipGuidListSite.invoke(item);
            if (!(rawClipList instanceof Iterable<?> clipGuids)) {
                throw validationFailure();
            }
            final List<String> orderedMaskIds = guidValues(sites, clipGuids);
            if (orderedMaskIds.isEmpty()) {
                continue;
            }
            final String targetId = guidValue(sites, guidSite.invoke(item), drawableGuidClass);
            final Object rawInverted = invertSite.invoke(item);
            if (!(rawInverted instanceof Boolean inverted)) {
                throw validationFailure();
            }
            snapshots.add(new ClipMaskSnapshot(targetId, orderedMaskIds, inverted, targetKind));
        }
    }

    private void collectOffscreenTargets(
            final GeneratedClipMaskCallSites sites,
            final Object modelSource,
            final VerifiedMethodCallSite listCallSite,
            final VerifiedClassCheck elementClassCheck,
            final VerifiedMethodCallSite useOffscreenSite,
            final VerifiedMethodCallSite clipGuidListSite,
            final VerifiedMethodCallSite guidSite,
            final VerifiedClassCheck guidClassCheck,
            final VerifiedMethodCallSite invertSite,
            final ClipMaskTargetKind targetKind,
            final List<ClipMaskSnapshot> snapshots) {
        final Object rawItems = listCallSite.invoke(modelSource);
        if (rawItems == null) {
            return;
        }
        if (!(rawItems instanceof Iterable<?> items)) {
            throw validationFailure();
        }
        for (Object item : items) {
            requireInstance(elementClassCheck, item);
            final Object rawOffscreen = useOffscreenSite.invoke(item);
            if (!(rawOffscreen instanceof Boolean useOffscreen)) {
                throw validationFailure();
            }
            if (!useOffscreen) {
                continue;
            }
            final Object rawClipList = clipGuidListSite.invoke(item);
            if (!(rawClipList instanceof Iterable<?> clipGuids)) {
                throw validationFailure();
            }
            final List<String> orderedMaskIds = guidValues(sites, clipGuids);
            if (orderedMaskIds.isEmpty()) {
                continue;
            }
            final String targetId = guidValue(sites, guidSite.invoke(item), guidClassCheck);
            final Object rawInverted = invertSite.invoke(item);
            if (!(rawInverted instanceof Boolean inverted)) {
                throw validationFailure();
            }
            snapshots.add(new ClipMaskSnapshot(targetId, orderedMaskIds, inverted, targetKind));
        }
    }

    private List<String> guidValues(final GeneratedClipMaskCallSites sites, final Iterable<?> rawGuids) {
        final List<String> values = new ArrayList<>();
        final VerifiedClassCheck drawableGuidClass = sites.drawableGuidClass();
        for (Object rawGuid : rawGuids) {
            values.add(guidValue(sites, rawGuid, drawableGuidClass));
        }
        return List.copyOf(values);
    }

    private String guidValue(
            final GeneratedClipMaskCallSites sites,
            final Object guidObject,
            final VerifiedClassCheck expectedGuidClass) {
        requireInstance(expectedGuidClass, guidObject);
        requireInstance(sites.guidClass(), guidObject);
        final Object value = sites.guidValue().invoke(guidObject);
        if (!(value instanceof String text) || text.isBlank()) {
            throw validationFailure();
        }
        return text;
    }

    private void requireInstance(final VerifiedClassCheck classCheck, final Object value) {
        if (value == null || !classCheck.isInstance(value)) {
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
