package dev.turboism.adapter.cubism.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CorePublicApiProviderFactoryTest {

    @BeforeEach
    void resetSyntheticCore() {
        SyntheticCore.version = new SyntheticVersion(11, 12, 13);
        TestCoreApiFixture.resetVersion();
    }

    @Test
    void safeModeAndFakeProviderExposeOnlyAdapterOwnedValues() {
        final CorePublicApiProvider safeMode = CorePublicApiProvider.safeMode();
        assertFalse(safeMode.available());
        assertEquals(CoreProviderFailure.Code.ADAPTER_UNAVAILABLE, failureCode(safeMode.runtimeVersion()));

        final CoreRuntimeVersion fakeVersion = new CoreRuntimeVersion(7, 8, 9);
        final CorePublicApiProvider fake = new TestFakeCorePublicApiProvider(fakeVersion);
        assertTrue(fake.available());
        assertEquals("cubism-core-fake", fake.providerId());
        assertEquals(fakeVersion, fake.runtimeVersion().value().orElseThrow());
        assertEquals(
                CoreRuntimeVersion.class,
                fake.runtimeVersion().value().orElseThrow().getClass());
    }

    @Test
    void selectsBothExactArtifactProfilesWithoutGuessingTheRuntimeTuple() {
        final CoreVersionExpectation expectation = CoreVersionExpectation.exact(11, 12, 13);

        final CorePublicApiProvider provider52 = CorePublicApiProviderFactory.admit(resolver("5.2.03"), expectation)
                .value()
                .orElseThrow();
        final CorePublicApiProvider provider53 = CorePublicApiProviderFactory.admit(resolver("5.3.02"), expectation)
                .value()
                .orElseThrow();

        assertEquals("cubism-core-public-5.2.03", provider52.providerId());
        final CorePublicApiProvider provider534 = CorePublicApiProviderFactory.admit(resolver("5.3.04"), expectation)
                .value()
                .orElseThrow();
        assertEquals("5.3.04", provider534.artifactProfile());
        assertTrue(provider534.capabilities().parameterRepeat());
        assertTrue(CoreStructuralTracerFactory.admit(provider534, resolver("5.3.04"))
                .isSuccess());
        assertEquals("5.2.03", provider52.artifactProfile());
        assertEquals("cubism-core-public-5.3.02", provider53.providerId());
        assertEquals("5.3.02", provider53.artifactProfile());
        assertEquals(
                new CoreRuntimeVersion(11, 12, 13),
                provider53.runtimeVersion().value().orElseThrow());
    }

    @Test
    void compatibleEditorUsesAdmittedCoreProfileAndStillChecksNativeTuple() {
        final var source = TestCoreApiFixture.resolver("5.3.02");
        final var compatible = dev.turboism.mapping.verification.TestVerifiedResolvers.createCompatible(
                "5.3.02",
                "5.3.04",
                CorePublicApiSelectorContract.ADAPTER_SLICE_ID,
                CorePublicApiSelectorContract.CAPABILITY_IDS,
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02").orElseThrow().stream()
                        .map(source::verifiedSelector)
                        .toList(),
                source.hostClassLoader());
        final var admitted = RuntimeCoreModelBackend.admit(compatible, CoreVersionExpectation.exact(11, 12, 13));
        assertTrue(admitted.isSuccess(), () -> admitted.failure().toString());
        admitted.value().orElseThrow().close();
        final var mismatch = RuntimeCoreModelBackend.admit(compatible, CoreVersionExpectation.exact(11, 12, 14));
        assertEquals(
                CoreProviderFailure.Code.VERSION_MISMATCH,
                mismatch.failure().orElseThrow().code());
    }

    @Test
    void mapsReviewedRecordVersionsToExactCoreRuntimeTuples() {
        // Every reviewed Cubism version resolves the tuple its live host reported
        // during the recorded owned-MOC/core-acquisition runs.
        final Map<String, CoreRuntimeVersion> observed = new java.util.LinkedHashMap<>();
        for (final String version : List.of(
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03")) {
            observed.put(version, new CoreRuntimeVersion(5, 0, 0));
        }
        for (final String version : List.of("5.2.00", "5.2.01", "5.2.02", "5.2.03")) {
            observed.put(version, new CoreRuntimeVersion(5, 0, 256));
        }
        for (final String version : List.of("5.3.00", "5.3.01", "5.3.02", "5.3.03")) {
            observed.put(version, new CoreRuntimeVersion(6, 0, 257));
        }
        observed.put("5.3.04", new CoreRuntimeVersion(6, 0, 513));
        observed.put("5.3.05", new CoreRuntimeVersion(6, 0, 513));
        assertEquals(ReviewedHostArtifacts.reviewedCubismVersions(), observed.keySet());
        observed.forEach((version, tuple) -> assertEquals(
                tuple,
                CoreVersionExpectation.reviewedProfile(version).exactVersion(),
                version + ": reviewed Core tuple drifted from the host-observed evidence"));
        assertTrue(CoreVersionExpectation.reviewedProfile("5.3.04").matches(new CoreRuntimeVersion(6, 0, 513)));
        assertFalse(CoreVersionExpectation.reviewedProfile("5.3.04").matches(new CoreRuntimeVersion(6, 0, 257)));
        assertFalse(CoreVersionExpectation.reviewedProfile("5.3.02").matches(new CoreRuntimeVersion(6, 0, 513)));
        assertThrows(IllegalArgumentException.class, () -> CoreVersionExpectation.reviewedProfile("5.4"));
    }

    @Test
    void admitsReviewedRecordVersionsThroughCanonicalArtifactProfiles() {
        final CoreVersionExpectation expectation = CoreVersionExpectation.exact(11, 12, 13);
        final CorePublicApiProvider provider52 = CorePublicApiProviderFactory.admit(
                        TestCoreApiFixture.resolverForReviewedVersion("5.2.03", "5.2.03"), expectation)
                .value()
                .orElseThrow();
        final CorePublicApiProvider provider53 = CorePublicApiProviderFactory.admit(
                        TestCoreApiFixture.resolverForReviewedVersion("5.3.02", "5.3.02"), expectation)
                .value()
                .orElseThrow();

        final CorePublicApiProvider provider534 = CorePublicApiProviderFactory.admit(resolver("5.3.04"), expectation)
                .value()
                .orElseThrow();
        assertEquals("5.3.04", provider534.artifactProfile());
        assertTrue(provider534.capabilities().parameterRepeat());
        assertTrue(CoreStructuralTracerFactory.admit(provider534, resolver("5.3.04"))
                .isSuccess());
        assertEquals("5.2.03", provider52.artifactProfile());
        assertEquals("5.3.02", provider53.artifactProfile());
    }

    @Test
    void admittedProvidersExposeVerifiedMocInspection() {
        final CorePublicApiProvider provider = CorePublicApiProviderFactory.admit(
                        resolver("5.3.02"), CoreVersionExpectation.exact(11, 12, 13))
                .value()
                .orElseThrow();

        assertTrue(provider.capabilities().mocInspection());
        assertEquals(6, provider.latestMocVersion().value().orElseThrow());
        assertEquals(5, provider.mocVersion(new byte[] {5, 1}).value().orElseThrow());
        assertTrue(provider.hasMocConsistency(new byte[] {5, 1}).value().orElseThrow());
        assertFalse(provider.hasMocConsistency(new byte[] {5, 0}).value().orElseThrow());
    }

    @Test
    void rejectsIncompleteOrUnsupportedEvidenceBeforeInvokingCore() {
        final CoreProviderResult<CorePublicApiProvider> missingAlias = CorePublicApiProviderFactory.admit(
                resolver("5.2.03", CorePublicApiSelectorContract.GET_PATCH), CoreVersionExpectation.exact(11, 12, 13));
        final CoreProviderResult<CorePublicApiProvider> unsupportedProfile =
                CorePublicApiProviderFactory.admit(resolver("5.4"), CoreVersionExpectation.exact(11, 12, 13));

        assertEquals(CoreProviderFailure.Code.EVIDENCE_REJECTED, failureCode(missingAlias));
        assertEquals(CoreProviderFailure.Code.EVIDENCE_REJECTED, failureCode(unsupportedProfile));
    }

    @Test
    void runtimeVersionMismatchFailsClosed() {
        final CoreProviderResult<CorePublicApiProvider> result =
                CorePublicApiProviderFactory.admit(resolver("5.3.02"), CoreVersionExpectation.exact(11, 12, 14));

        assertFalse(result.isSuccess());
        assertEquals(CoreProviderFailure.Code.VERSION_MISMATCH, failureCode(result));
    }

    @Test
    void nullAndInvalidVersionObjectsFailClosedWithoutRawValueLeakage() {
        final CoreProviderResult<CorePublicApiProvider> nullResult = CorePublicApiProviderFactory.admit(
                resolver(
                        "5.2.03",
                        NullCore.class,
                        SyntheticVersion.class,
                        descriptor(SyntheticVersion.class),
                        "()I",
                        null,
                        NullCore.class.getClassLoader()),
                CoreVersionExpectation.exact(11, 12, 13));
        final CoreProviderResult<CorePublicApiProvider> invalidScalarResult = CorePublicApiProviderFactory.admit(
                resolver(
                        "5.2.03",
                        WrongScalarCore.class,
                        WrongScalarVersion.class,
                        descriptor(WrongScalarVersion.class),
                        "()Ljava/lang/String;",
                        null,
                        WrongScalarCore.class.getClassLoader()),
                CoreVersionExpectation.exact(11, 12, 13));

        assertEquals(CoreProviderFailure.Code.INVALID_VERSION, failureCode(nullResult));
        assertEquals(CoreProviderFailure.Code.INVALID_VERSION, failureCode(invalidScalarResult));
        assertTrue(nullResult.value().isEmpty());
        assertTrue(invalidScalarResult.value().isEmpty());
    }

    @Test
    void wrongDescriptorAndWrongClassloaderFailAsResolutionErrors() {
        final CoreProviderResult<CorePublicApiProvider> wrongDescriptor = CorePublicApiProviderFactory.admit(
                resolver(
                        "5.2.03",
                        SyntheticCore.class,
                        SyntheticVersion.class,
                        "()Ljava/lang/Object;",
                        "()I",
                        null,
                        SyntheticCore.class.getClassLoader()),
                CoreVersionExpectation.exact(11, 12, 13));
        final CoreProviderResult<CorePublicApiProvider> wrongClassloader = CorePublicApiProviderFactory.admit(
                resolver(
                        "5.2.03",
                        SyntheticCore.class,
                        SyntheticVersion.class,
                        descriptor(SyntheticVersion.class),
                        "()I",
                        null,
                        ClassLoader.getPlatformClassLoader()),
                CoreVersionExpectation.exact(11, 12, 13));

        assertEquals(CoreProviderFailure.Code.RESOLUTION_FAILED, failureCode(wrongDescriptor));
        assertEquals(CoreProviderFailure.Code.RESOLUTION_FAILED, failureCode(wrongClassloader));
    }

    @Test
    void throwingVersionProbeFailsAsInvocationError() {
        final CoreProviderResult<CorePublicApiProvider> result = CorePublicApiProviderFactory.admit(
                resolver(
                        "5.3.02",
                        ThrowingCore.class,
                        SyntheticVersion.class,
                        descriptor(SyntheticVersion.class),
                        "()I",
                        null,
                        ThrowingCore.class.getClassLoader()),
                CoreVersionExpectation.exact(11, 12, 13));

        assertEquals(CoreProviderFailure.Code.INVOCATION_FAILED, failureCode(result));
    }

    @Test
    void negativeVersionComponentsAreRejectedAtTheAdapterBoundary() {
        assertThrows(IllegalArgumentException.class, () -> new CoreRuntimeVersion(-1, 0, 0));
    }

    @Test
    void reportsExactCapabilityMatrixAcrossAllTwentyOneReviewedProfiles() {
        final CoreVersionExpectation expectation = CoreVersionExpectation.exact(11, 12, 13);
        int extendedBlendCount = 0;
        int offscreenCount = 0;
        int partialUpdateCount = 0;
        int parameterRepeatCount = 0;

        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final CorePublicApiProvider provider = CorePublicApiProviderFactory.admit(resolver(version), expectation)
                    .value()
                    .orElseThrow();
            final var capabilities = provider.capabilities();
            final boolean is52OrLater = version.compareTo("5.2.00") >= 0;
            final boolean is53OrLater = version.compareTo("5.3.00") >= 0;

            assertEquals(is53OrLater, capabilities.parameterRepeat(), version + ": parameterRepeat");
            assertEquals(is53OrLater, capabilities.extendedBlendModes(), version + ": extendedBlendModes");
            assertEquals(is53OrLater, capabilities.offscreenRendering(), version + ": offscreenRendering");
            assertEquals(is52OrLater, capabilities.partialUpdate(), version + ": partialUpdate");
            assertTrue(capabilities.drawableTypedFlags(), version + ": drawableTypedFlags");
            assertTrue(capabilities.mocInspection(), version + ": mocInspection");

            if (capabilities.parameterRepeat()) parameterRepeatCount++;
            if (capabilities.extendedBlendModes()) extendedBlendCount++;
            if (capabilities.offscreenRendering()) offscreenCount++;
            if (capabilities.partialUpdate()) partialUpdateCount++;
        }

        assertEquals(21, ReviewedHostArtifacts.reviewedCubismVersions().size());
        assertEquals(6, parameterRepeatCount);
        assertEquals(6, extendedBlendCount);
        assertEquals(6, offscreenCount);
        assertEquals(10, partialUpdateCount);

        final var safeCaps = CorePublicApiProvider.safeMode().capabilities();
        assertFalse(safeCaps.parameterRepeat());
        assertFalse(safeCaps.drawableTypedFlags());
        assertFalse(safeCaps.mocInspection());
        assertFalse(safeCaps.extendedBlendModes());
        assertFalse(safeCaps.offscreenRendering());
        assertFalse(safeCaps.partialUpdate());
    }

    private static CoreProviderFailure.Code failureCode(final CoreProviderResult<?> result) {
        return result.failure().orElseThrow().code();
    }

    private static VerifiedMemberResolver resolver(final String artifactProfile) {
        return TestCoreApiFixture.resolver(artifactProfile);
    }

    private static VerifiedMemberResolver resolver(final String artifactProfile, final String omittedAlias) {
        return TestCoreApiFixture.resolver(artifactProfile, omittedAlias);
    }

    private static VerifiedMemberResolver resolver(
            final String artifactProfile,
            final Class<?> coreType,
            final Class<?> versionType,
            final String versionDescriptor,
            final String majorDescriptor,
            final String omittedAlias,
            final ClassLoader classLoader) {
        return TestCoreApiFixture.resolver(
                artifactProfile, coreType, versionType, versionDescriptor, majorDescriptor, omittedAlias, classLoader);
    }

    private static String descriptor(final Class<?> returnType) {
        return TestCoreApiFixture.objectDescriptor(returnType);
    }

    public static final class SyntheticCore {
        private static SyntheticVersion version;

        public static SyntheticVersion getVersion() {
            return version;
        }

        public static int getLatestMocVersion() {
            return 6;
        }

        public static int getMocVersion(final byte[] bytes) {
            return bytes.length;
        }

        public static boolean hasMocConsistency(final byte[] bytes) {
            return bytes.length > 0;
        }
    }

    public record SyntheticVersion(int major, int minor, int patch) {
        public int getMajor() {
            return major;
        }

        public int getMinor() {
            return minor;
        }

        public int getPatch() {
            return patch;
        }
    }

    public static final class NullCore {
        public static SyntheticVersion getVersion() {
            return null;
        }

        public static int getLatestMocVersion() {
            return 6;
        }

        public static int getMocVersion(final byte[] bytes) {
            return bytes.length;
        }

        public static boolean hasMocConsistency(final byte[] bytes) {
            return bytes.length > 0;
        }
    }

    public static final class ThrowingCore {
        public static SyntheticVersion getVersion() {
            throw new IllegalStateException("synthetic failure");
        }

        public static int getLatestMocVersion() {
            return 6;
        }

        public static int getMocVersion(final byte[] bytes) {
            return bytes.length;
        }

        public static boolean hasMocConsistency(final byte[] bytes) {
            return bytes.length > 0;
        }
    }

    public static final class WrongScalarCore {
        public static WrongScalarVersion getVersion() {
            return new WrongScalarVersion();
        }

        public static int getLatestMocVersion() {
            return 6;
        }

        public static int getMocVersion(final byte[] bytes) {
            return bytes.length;
        }

        public static boolean hasMocConsistency(final byte[] bytes) {
            return bytes.length > 0;
        }
    }

    public static final class WrongScalarVersion {
        public String getMajor() {
            return "11";
        }

        public int getMinor() {
            return 12;
        }

        public int getPatch() {
            return 13;
        }
    }

    private record TestFakeCorePublicApiProvider(CoreRuntimeVersion version) implements CorePublicApiProvider {

        @Override
        public String providerId() {
            return "cubism-core-fake";
        }

        @Override
        public String artifactProfile() {
            return "synthetic";
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public CoreProviderResult<CoreRuntimeVersion> runtimeVersion() {
            return CoreProviderResult.success(version);
        }
    }
}
