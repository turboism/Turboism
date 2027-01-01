package dev.turboism.adapter.cubism.externalapp;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reviewed host contract for the external-application WebSocket {@code SET_CALLBACK} guard hook.
 *
 * <p>All obfuscated host class, method, and field names come strictly from the externalized
 * {@code target-classes/external-app-callback.json} table (aligned with
 * {@code compatibility/cubism/verification-src/integration-external-app.json}). Cubism 5.0.00–5.0.05
 * lack the external-application WebSocket package and therefore return {@link Optional#empty()}.</p>
 *
 * @param version reviewed Cubism release version
 * @param serverOwner internal name of the WebSocket server class owning {@code SET_CALLBACK}
 * @param setCallbackMethod name of the {@code SET_CALLBACK} method
 * @param setCallbackDescriptor exact JVM descriptor of {@code SET_CALLBACK}
 * @param callbackField name of the single-slot callback field
 * @param callbackFieldDescriptor exact JVM descriptor of the callback field
 * @param targetClasses reviewed host internal class names for this release
 */
public record ExternalAppCallbackHookTarget(
        String version,
        String serverOwner,
        String setCallbackMethod,
        String setCallbackDescriptor,
        String callbackField,
        String callbackFieldDescriptor,
        List<String> targetClasses) {

    /** Operator-facing hook identity the startup kill switch matches. */
    public static final String HOOK_ID = "cubism.external-app.callback-chain";

    /** Reviewed target-class table resource name. */
    public static final String TARGET_CLASSES_RESOURCE = "external-app-callback";

    private static final String SERVER_OWNER = "serverOwner";
    private static final String SET_CALLBACK_METHOD = "setCallbackMethod";
    private static final String SET_CALLBACK_DESCRIPTOR = "setCallbackDescriptor";
    private static final String CALLBACK_FIELD = "callbackField";
    private static final String CALLBACK_FIELD_DESCRIPTOR = "callbackFieldDescriptor";

    private static final Set<String> SUPPORTED_VERSIONS =
            ReviewedResourceTable.supportedVersions(TARGET_CLASSES_RESOURCE);

    private static final Map<String, ExternalAppCallbackHookTarget> TARGETS = loadTargets();

    /**
     * Validates required target fields and stores an immutable copy of {@code targetClasses}.
     *
     * @param version reviewed Cubism release version
     * @param serverOwner internal name of the WebSocket server class owning {@code SET_CALLBACK}
     * @param setCallbackMethod name of the {@code SET_CALLBACK} method
     * @param setCallbackDescriptor exact JVM descriptor of {@code SET_CALLBACK}
     * @param callbackField name of the single-slot callback field
     * @param callbackFieldDescriptor exact JVM descriptor of the callback field
     * @param targetClasses reviewed host internal class names for this release
     */
    public ExternalAppCallbackHookTarget {
        Requirements.text(version, "version");
        Requirements.text(serverOwner, "serverOwner");
        Requirements.text(setCallbackMethod, "setCallbackMethod");
        Requirements.text(setCallbackDescriptor, "setCallbackDescriptor");
        Requirements.text(callbackField, "callbackField");
        Requirements.text(callbackFieldDescriptor, "callbackFieldDescriptor");
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Resolves the reviewed {@code SET_CALLBACK} hook target for an exact host artifact.
     *
     * @param digest digest of the host JAR actually loaded
     * @return the matching target on Cubism 5.1.00+, or empty on 5.0.x or unreviewed artifacts
     */
    public static Optional<ExternalAppCallbackHookTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest).flatMap(ExternalAppCallbackHookTarget::forReviewedVersion);
    }

    /**
     * Resolves the reviewed {@code SET_CALLBACK} hook target for a reviewed Cubism version string.
     *
     * @param cubismVersion reviewed Cubism release version
     * @return the matching target on Cubism 5.1.00+, or empty on 5.0.x or unreviewed versions
     */
    public static Optional<ExternalAppCallbackHookTarget> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return Optional.ofNullable(TARGETS.get(cubismVersion));
    }

    /**
     * Returns all target class names mapped for a reviewed Cubism version.
     *
     * @param version dotted Cubism release string
     * @return immutable list of reviewed class internal names, or empty when unsupported
     */
    public static List<String> targetClasses(final String version) {
        Objects.requireNonNull(version, "version");
        if (!SUPPORTED_VERSIONS.contains(version)) {
            return List.of();
        }
        return ReviewedResourceTable.classes(TARGET_CLASSES_RESOURCE, version);
    }

    private static Map<String, ExternalAppCallbackHookTarget> loadTargets() {
        final Map<String, List<String>> classes = ReviewedResourceTable.load(TARGET_CLASSES_RESOURCE);
        final Map<String, ExternalAppCallbackHookTarget> bound = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : classes.entrySet()) {
            final String version = entry.getKey();
            if (!SUPPORTED_VERSIONS.contains(version) || !ReviewedHostArtifacts.admitsFullRuntime(version)) {
                continue;
            }
            final String owner = ReviewedResourceTable.value(TARGET_CLASSES_RESOURCE, version, SERVER_OWNER);
            final List<String> declared = entry.getValue();
            if (!declared.equals(List.of(owner))) {
                throw new IllegalStateException("external-app-callback table scopes " + declared + " for version "
                        + version + " but names " + owner);
            }
            bound.put(
                    version,
                    new ExternalAppCallbackHookTarget(
                            version,
                            owner,
                            ReviewedResourceTable.value(TARGET_CLASSES_RESOURCE, version, SET_CALLBACK_METHOD),
                            ReviewedResourceTable.value(TARGET_CLASSES_RESOURCE, version, SET_CALLBACK_DESCRIPTOR),
                            ReviewedResourceTable.value(TARGET_CLASSES_RESOURCE, version, CALLBACK_FIELD),
                            ReviewedResourceTable.value(TARGET_CLASSES_RESOURCE, version, CALLBACK_FIELD_DESCRIPTOR),
                            declared));
        }
        return Collections.unmodifiableMap(bound);
    }
}
