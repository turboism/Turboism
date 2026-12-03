package dev.turboism.compatibility.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Pins exact version+build review admission, including deep-adaptation targets. */
final class ReviewedCubismReleasesTest {

    @ParameterizedTest
    @CsvSource({
        "5.2.03, 502030002, true",
        "5.3.02, 503020001, true",
        "5.3.03, 503030001, true",
        "5.2.03, 502030001, false",
        "5.3.02, 503020002, false",
        "5.3.03, 503030002, false",
        "5.3.99, 503990001, false",
        "5.3.02, 503030001, false",
        "5.3.2, 503020001, false",
        "5.3.02, 0, false"
    })
    void reviewRequiresTheObservedVersionAndBuild(final String version, final int build, final boolean reviewed) {
        assertEquals(reviewed, ReviewedCubismReleases.isReviewed(version, build));
    }

    @ParameterizedTest
    @CsvSource({"5.1.99, 501990000", "5.9.99, 509990001", "6.0.00, 600000001"})
    void unknownOrUnreviewedFutureVersionsFailClosed(final String version, final int build) {
        assertFalse(ReviewedCubismReleases.isReviewed(version, build));
    }

    @Test
    void nullVersionFailsClosedByContract() {
        assertThrows(NullPointerException.class, () -> ReviewedCubismReleases.isReviewed(null, 503020001));
    }

    @ParameterizedTest
    @CsvSource({"5.0.00, 5, 5.0", "5.2.03, 5, 5.2", "5.3.05, 5, 5.3"})
    void parsesTheDeclaredVersionGroups(final String raw, final int major, final String majorMinor) {
        final CubismVersion version = CubismVersion.parse(raw);
        assertEquals(raw, version.raw());
        assertEquals(major, version.major());
        assertEquals(majorMinor, version.majorMinor());
        assertEquals(raw, version.toString());
        assertTrue(CubismVersion.isWellFormed(raw));
    }

    @Test
    void comparesEveryGroupNumericallyDespiteLeadingZeros() {
        assertEquals(0, CubismVersion.parse("5.0.00").compareTo(CubismVersion.parse("5.00.0")));
        assertEquals(CubismVersion.parse("5.0.00"), CubismVersion.parse("5.00.0"));
        assertTrue(CubismVersion.parse("5.0.00").compareTo(CubismVersion.parse("5.0.01")) < 0);
        assertTrue(CubismVersion.parse("5.3.05").compareTo(CubismVersion.parse("5.2.99")) > 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.3", "5", "5.3.2.1", "5..02", "v5.3.02", " 5.3.02", "5.3.02 ", ""})
    void rejectsEveryNonExactShape(final String raw) {
        assertFalse(CubismVersion.isWellFormed(raw));
        assertTrue(CubismVersion.tryParse(raw).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CubismVersion.parse(raw));
    }

    @Test
    void nullFailsClosedForTheVersionValueType() {
        assertFalse(CubismVersion.isWellFormed(null));
        assertTrue(CubismVersion.tryParse(null).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CubismVersion.parse(null));
    }

    @Test
    void admitsExactlyTheMajorsTheReviewedTableDeclares() {
        assertTrue(ReviewedCubismReleases.isAdmittedMajor(5));
        assertFalse(ReviewedCubismReleases.isAdmittedMajor(4));
        // The 5.3 releases declare Core 6; an Editor major must never be read from that column.
        assertFalse(ReviewedCubismReleases.isAdmittedMajor(6));
    }
}
