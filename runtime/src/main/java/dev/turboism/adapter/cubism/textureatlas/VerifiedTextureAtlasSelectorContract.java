package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.mapping.verification.selector.TextureAtlasSelectorContract;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Exact-version selector contract for the texture-atlas authoring provider.
 *
 * <p>The alias catalog is shared by every admitted host and delegated to
 * {@link TextureAtlasSelectorContract} so capability admission and runtime
 * authorization resolve the same sets; what differs per exact Cubism version
 * is declared as data in {@link Profile} rows looked up through
 * {@link #profileFor(String)}, so no type name encodes a version.</p>
 */
public final class VerifiedTextureAtlasSelectorContract {

    /** Adapter slice id. */
    public static final String ADAPTER_SLICE_ID = TextureAtlasSelectorContract.ADAPTER_SLICE_ID;
    /** Capability id. */
    public static final String CAPABILITY_ID = TextureAtlasSelectorContract.LAYOUT_WRITE_CAPABILITY_ID;

    /** Required aliases. */
    public static final Set<String> REQUIRED_ALIASES = TextureAtlasSelectorContract.REQUIRED_ALIASES;

    /** Hook aliases. */
    public static final Set<String> HOOK_ALIASES = TextureAtlasSelectorContract.HOOK_ALIASES;

    /** Auto layout hook aliases. */
    public static final Set<String> AUTO_LAYOUT_HOOK_ALIASES = TextureAtlasSelectorContract.AUTO_LAYOUT_HOOK_ALIASES;

    /** Native invocation aliases. */
    public static final Set<String> NATIVE_INVOCATION_ALIASES = TextureAtlasSelectorContract.NATIVE_INVOCATION_ALIASES;

    /** Dialog injection aliases. */
    public static final Set<String> DIALOG_INJECTION_ALIASES = TextureAtlasSelectorContract.DIALOG_INJECTION_ALIASES;

    // The statistics view contribution is verified across all reviewed 5.0–5.3 profiles.
    /** Statistics aliases. */
    public static final Set<String> STATISTICS_ALIASES = TextureAtlasSelectorContract.STATISTICS_ALIASES;

    /** Verified native TAE_DataModel page-edit command, undo, and tab-rebuild aliases. */
    public static final Set<String> PAGE_EDIT_ALIASES = TextureAtlasSelectorContract.PAGE_EDIT_ALIASES;

    /**
     * The complete reviewed selector scope bound to one exact Cubism version. All members are
     * immutable sets populated from the JSON-gated host-symbols table.
     *
     * @param cubismVersion the cubism version
     * @param requiredAliases the required aliases
     * @param hookAliases the hook aliases
     * @param autoLayoutHookAliases the auto layout hook aliases
     * @param nativeInvocationAliases the native invocation aliases
     * @param dialogInjectionAliases the dialog injection aliases
     * @param statisticsAliases the statistics aliases
     */
    public record Profile(
            String cubismVersion,
            Set<String> requiredAliases,
            Set<String> hookAliases,
            Set<String> autoLayoutHookAliases,
            Set<String> nativeInvocationAliases,
            Set<String> dialogInjectionAliases,
            Set<String> statisticsAliases) {}

    private static final Map<String, Profile> PROFILES =
            ReviewedResourceTable.supportedVersions("host-symbols", "textureAtlasNativeInvocation.supportedSince")
                    .stream()
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(
                            java.util.function.Function.identity(),
                            version -> new Profile(
                                    version,
                                    REQUIRED_ALIASES,
                                    HOOK_ALIASES,
                                    AUTO_LAYOUT_HOOK_ALIASES,
                                    NATIVE_INVOCATION_ALIASES,
                                    DIALOG_INJECTION_ALIASES,
                                    STATISTICS_ALIASES)));

    /**
     * Returns the reviewed profile for one exact Cubism version.
     *
     * @param cubismVersion the version reported by the verified resolver
     * @return the bound profile, or empty when no reviewed record covers that version
     */
    public static Optional<Profile> profileFor(final String cubismVersion) {
        return Optional.ofNullable(PROFILES.get(cubismVersion));
    }

    private VerifiedTextureAtlasSelectorContract() {}
}
