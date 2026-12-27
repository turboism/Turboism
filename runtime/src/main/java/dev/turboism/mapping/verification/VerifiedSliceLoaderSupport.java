package dev.turboism.mapping.verification;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Shared package-private loader and per-slice cache for reviewed verification slice records.
 *
 * <p>Each public slice loader owns its own {@code VerifiedSliceLoaderSupport} instance so that
 * {@link WeakHashMap} cache entries and synchronization locks remain isolated per slice.</p>
 */
final class VerifiedSliceLoaderSupport {

    private static final String RESOURCE_PREFIX = "META-INF/turboism/verification/cubism-";
    private static final String TEST_VERIFICATION_DIR_PROPERTY = "turboism.test.verificationDir";

    private final String resourceSuffix;
    private final String adapterSliceId;
    private final Set<String> capabilityIds;
    private final Set<String> requiredAliases;
    private final Supplier<Set<String>> reviewedVersionsSupplier;
    private final Map<VerifiedMemberResolver, Optional<VerifiedMemberResolver>> cache = new WeakHashMap<>();

    VerifiedSliceLoaderSupport(
            final String resourceSuffix,
            final String adapterSliceId,
            final Set<String> capabilityIds,
            final Set<String> requiredAliases,
            final Supplier<Set<String>> reviewedVersionsSupplier) {
        this.resourceSuffix = Objects.requireNonNull(resourceSuffix, "resourceSuffix");
        this.adapterSliceId = Objects.requireNonNull(adapterSliceId, "adapterSliceId");
        this.capabilityIds = Set.copyOf(Objects.requireNonNull(capabilityIds, "capabilityIds"));
        this.requiredAliases = Set.copyOf(Objects.requireNonNull(requiredAliases, "requiredAliases"));
        this.reviewedVersionsSupplier = Objects.requireNonNull(reviewedVersionsSupplier, "reviewedVersionsSupplier");
    }

    Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        synchronized (cache) {
            final Optional<VerifiedMemberResolver> cached = cache.get(editorResolver);
            if (cached != null) {
                return cached;
            }
        }
        final Optional<VerifiedMemberResolver> loaded =
                loadUncached(editorResolver.admittedCubismVersion(), editorResolver.hostClassLoader());
        synchronized (cache) {
            cache.put(editorResolver, loaded);
        }
        return loaded;
    }

    Optional<VerifiedMemberResolver> loadForVersion(final String cubismVersion, final ClassLoader hostClassLoader) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        return loadUncached(cubismVersion, hostClassLoader);
    }

    private Optional<VerifiedMemberResolver> loadUncached(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        final Set<String> reviewedVersions = reviewedVersionsSupplier.get();
        if (cubismVersion == null
                || cubismVersion.isBlank()
                || reviewedVersions == null
                || !reviewedVersions.contains(cubismVersion)) {
            return Optional.empty();
        }
        final String fileName = "cubism-" + cubismVersion + resourceSuffix;
        final String resourcePath = RESOURCE_PREFIX + cubismVersion + resourceSuffix;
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
        final List<StaticSelectorResult> results =
                new ArrayList<>(record.selectors().size());
        for (final StaticSelector selector : record.selectors()) {
            selectors.put(selector.alias(), selector);
            results.add(new StaticSelectorResult(selector, StaticVerificationStatus.VERIFIED_STATIC, "verified"));
        }
        if (!selectors.keySet().containsAll(requiredAliases)) {
            return Optional.empty();
        }
        final StaticVerificationReport report =
                new StaticVerificationReport(record.artifact(), record.artifact(), true, results);
        final VerifiedAccessPlan plan = VerifiedAccessPlan.from(record, report);
        if (!plan.authorizesFeatureSet(adapterSliceId, capabilityIds, requiredAliases)) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedMemberResolver(plan, hostClassLoader));
    }

    private static byte[] readVerificationRecordBytes(final String resourcePath, final String fileName) {
        final ClassLoader loader = VerifiedSliceLoaderSupport.class.getClassLoader();
        try (InputStream stream = loader != null
                ? loader.getResourceAsStream(resourcePath)
                : ClassLoader.getSystemResourceAsStream(resourcePath)) {
            if (stream != null) {
                return stream.readAllBytes();
            }
        } catch (IOException ignored) {
            return null;
        }
        final String testDir = System.getProperty(TEST_VERIFICATION_DIR_PROPERTY);
        if (testDir != null && !testDir.isBlank()) {
            final Path path = Path.of(testDir, fileName);
            if (Files.isRegularFile(path)) {
                try {
                    return Files.readAllBytes(path);
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}
