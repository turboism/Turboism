package dev.turboism.mapping.verification;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Loads and caches the reviewed {@code deformer-lifecycle} {@link VerifiedMemberResolver} for the
 * active Cubism Editor version from the embedded verification record resource.
 *
 * <p>Fails closed with {@link Optional#empty()} whenever the admitted Cubism version is unreviewed,
 * the embedded record is missing, or schema validation fails.</p>
 */
public final class DeformerLifecycleSliceLoader {

    private static final String RESOURCE_PREFIX = "META-INF/turboism/verification/cubism-";
    private static final String RESOURCE_SUFFIX = "-deformer-lifecycle.json";

    private static final Map<VerifiedMemberResolver, Optional<VerifiedMemberResolver>> CACHE = new WeakHashMap<>();

    private DeformerLifecycleSliceLoader() {}

    /**
     * Resolves the verified {@code deformer-lifecycle} slice resolver for {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code deformer-lifecycle} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        synchronized (CACHE) {
            final Optional<VerifiedMemberResolver> cached = CACHE.get(editorResolver);
            if (cached != null) {
                return cached;
            }
        }
        final Optional<VerifiedMemberResolver> loaded =
                loadUncached(editorResolver.admittedCubismVersion(), editorResolver.hostClassLoader());
        synchronized (CACHE) {
            CACHE.put(editorResolver, loaded);
        }
        return loaded;
    }

    /**
     * Loads a {@code deformer-lifecycle} {@link VerifiedMemberResolver} for an explicit reviewed
     * Cubism version and host {@link ClassLoader}.
     *
     * @param cubismVersion reviewed Cubism Editor version string (e.g. {@code "5.3.05"})
     * @param hostClassLoader host class loader to bind resolved members against
     * @return verified resolver, or empty when the version is unreviewed or its record is absent
     */
    public static Optional<VerifiedMemberResolver> loadForVersion(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        return loadUncached(cubismVersion, hostClassLoader);
    }

    private static Optional<VerifiedMemberResolver> loadUncached(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        if (cubismVersion == null
                || cubismVersion.isBlank()
                || !DeformerLifecycleVerificationManifest.reviewedCubismVersions()
                        .contains(cubismVersion)) {
            return Optional.empty();
        }
        final String fileName = "cubism-" + cubismVersion + RESOURCE_SUFFIX;
        final String resourcePath = RESOURCE_PREFIX + cubismVersion + RESOURCE_SUFFIX;
        final byte[] bytes = readVerificationRecordBytes(resourcePath, fileName);
        if (bytes == null) {
            return Optional.empty();
        }
        final StaticVerificationRecord record;
        try {
            record = new StaticVerificationRecordLoader()
                    .load(bytes, resourcePath)
                    .record();
        } catch (IOException | IllegalArgumentException ignored) {
            return Optional.empty();
        }
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        final java.util.List<StaticSelectorResult> results =
                new java.util.ArrayList<>(record.selectors().size());
        for (final StaticSelector selector : record.selectors()) {
            selectors.put(selector.alias(), selector);
            results.add(new StaticSelectorResult(selector, StaticVerificationStatus.VERIFIED_STATIC, "verified"));
        }
        if (!selectors.keySet().containsAll(DeformerLifecycleVerificationManifest.REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final StaticVerificationReport report =
                new StaticVerificationReport(record.artifact(), record.artifact(), true, results);
        final VerifiedAccessPlan plan = VerifiedAccessPlan.from(record, report);
        if (!plan.authorizesFeatureSet(
                DeformerLifecycleVerificationManifest.ADAPTER_SLICE_ID,
                DeformerLifecycleVerificationManifest.CAPABILITY_IDS,
                DeformerLifecycleVerificationManifest.REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedMemberResolver(plan, hostClassLoader));
    }

    private static byte[] readVerificationRecordBytes(final String resourcePath, final String fileName) {
        final ClassLoader loader = DeformerLifecycleSliceLoader.class.getClassLoader();
        try (InputStream stream = loader != null
                ? loader.getResourceAsStream(resourcePath)
                : ClassLoader.getSystemResourceAsStream(resourcePath)) {
            if (stream != null) {
                return stream.readAllBytes();
            }
        } catch (IOException ignored) {
            return null;
        }
        final String testDir = System.getProperty("turboism.test.verificationDir");
        if (testDir != null && !testDir.isBlank()) {
            final java.nio.file.Path path = java.nio.file.Path.of(testDir, fileName);
            if (java.nio.file.Files.isRegularFile(path)) {
                try {
                    return java.nio.file.Files.readAllBytes(path);
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}
