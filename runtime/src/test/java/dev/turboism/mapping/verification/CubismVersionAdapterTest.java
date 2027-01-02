package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pins the per-generation binding contract of {@link CubismVersionAdapter}. */
class CubismVersionAdapterTest {

    private static final String FIXTURE_TABLE = "test-version-adapter";
    private static final String UNADMITTED_TABLE = "test-version-adapter-unadmitted";
    private static final String FIXTURE_HOST = "com/example/AdapterHost";
    private static final String FIXTURE_BINARY_HOST = "com.example.AdapterHost";
    private static final String UNREVIEWED_VERSION = "5.4.00";
    private static final HostArtifactDigest UNREVIEWED_ARTIFACT = new HostArtifactDigest(7L, "0".repeat(64));

    @Test
    void bindsEveryReviewedVersionInReviewedOrder() {
        final CubismVersionAdapter<String> adapter = CubismVersionAdapter.ofTable(FIXTURE_TABLE, VersionFacts::version);

        assertEquals(ReviewedReleaseTable.versions(), adapter.supportedVersions());
        assertEquals(FIXTURE_TABLE, adapter.tableName());
        for (final String version : adapter.supportedVersions()) {
            assertEquals(version, adapter.requireForVersion(version), version);
        }
    }

    @Test
    void readsEveryFixtureFactThroughTheVersionView() {
        final CubismVersionAdapter<String> adapter = CubismVersionAdapter.ofTable(
                FIXTURE_TABLE,
                facts -> facts.version() + "|" + facts.binaryClassName("hostName") + "|" + facts.flag("enabledFlag")
                        + "|" + facts.flag("disabledFlag") + "|" + String.join(",", facts.classes()));

        assertEquals(
                ReviewedHostArtifacts.CUBISM_5_3_02_VERSION + "|" + FIXTURE_BINARY_HOST + "|true|false|" + FIXTURE_HOST,
                adapter.requireForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02));
        assertEquals(List.of(FIXTURE_HOST), adapter.targetClasses(ReviewedHostArtifacts.CUBISM_5_3_02_VERSION));
    }

    @Test
    void refusesUnreviewedArtifactsAndVersions() {
        final CubismVersionAdapter<String> adapter = CubismVersionAdapter.ofTable(FIXTURE_TABLE, VersionFacts::version);

        assertTrue(adapter.forArtifact(UNREVIEWED_ARTIFACT).isEmpty());
        assertTrue(adapter.forReviewedVersion(UNREVIEWED_VERSION).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> adapter.requireForArtifact(UNREVIEWED_ARTIFACT));
        assertThrows(IllegalArgumentException.class, () -> adapter.requireForVersion(UNREVIEWED_VERSION));
        assertThrows(IllegalArgumentException.class, () -> adapter.targetClasses(UNREVIEWED_VERSION));
    }

    @Test
    void fullRuntimeTablesSkipReviewedVersionsTheRuntimeKeepsClosed() {
        final CubismVersionAdapter<String> adapter =
                CubismVersionAdapter.ofFullRuntimeTable(UNADMITTED_TABLE, VersionFacts::version);
        final CubismVersionAdapter<String> all = CubismVersionAdapter.ofTable(UNADMITTED_TABLE, VersionFacts::version);

        assertEquals(List.of(ReviewedHostArtifacts.CUBISM_5_3_02_VERSION), adapter.supportedVersions());
        assertEquals(List.of(ReviewedHostArtifacts.CUBISM_5_3_02_VERSION, UNREVIEWED_VERSION), all.supportedVersions());
        assertFalse(all.forReviewedVersion(UNREVIEWED_VERSION).isEmpty());
        assertTrue(adapter.forReviewedVersion(UNREVIEWED_VERSION).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> adapter.requireForVersion(UNREVIEWED_VERSION));
    }

    @Test
    void missingNamedValuesFailClosedDuringBinding() {
        assertThrows(
                IllegalStateException.class,
                () -> CubismVersionAdapter.ofTable(FIXTURE_TABLE, facts -> facts.value("absentId")));
        assertThrows(
                IllegalStateException.class,
                () -> CubismVersionAdapter.ofTable(FIXTURE_TABLE, facts -> facts.flag("mistypedFlag")));
    }

    @Test
    void aNullBinderResultFailsClosedDuringBinding() {
        assertThrows(NullPointerException.class, () -> CubismVersionAdapter.ofTable(FIXTURE_TABLE, facts -> null));
    }
}
