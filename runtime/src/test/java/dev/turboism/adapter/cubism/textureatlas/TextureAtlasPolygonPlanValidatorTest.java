package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextureAtlasPolygonPlanValidatorTest {

    private static TextureAtlasPolygonItem item(
            final String id, final double w, final double h, final double[] matrix, final boolean placed) {
        return new TextureAtlasPolygonItem(
                id,
                (int) w,
                (int) h,
                TextureAtlasOutline.rect(w, h),
                TextureAtlasItemLayoutPolicy.participating(id),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                placed);
    }

    private static TextureAtlasPolygonConstraints constraints(
            final int w,
            final int h,
            final int margin,
            final TextureAtlasRotationMode mode,
            final double requestedScale) {
        return new TextureAtlasPolygonConstraints(
                w,
                h,
                margin,
                mode,
                requestedScale,
                TextureAtlasLayoutBackend.DALSOO_POLYGON,
                TextureAtlasLayoutQuality.BALANCED);
    }

    private static TextureAtlasPolygonConstraints constraints(
            final int w, final int h, final int margin, final TextureAtlasRotationMode mode) {
        return constraints(w, h, margin, mode, 0);
    }

    private static TextureAtlasPolygonPlan plan(
            final int w,
            final int h,
            final List<TextureAtlasPolygonPlacement> placements,
            final List<String> overflow) {
        return new TextureAtlasPolygonPlan(
                w, h, 1.0, placements, overflow, TextureAtlasLayoutBackend.DALSOO_POLYGON, java.util.Map.of());
    }

    private static TextureAtlasPolygonPlan plan(
            final int w,
            final int h,
            final double scale,
            final List<TextureAtlasPolygonPlacement> placements,
            final List<String> overflow) {
        return new TextureAtlasPolygonPlan(
                w, h, scale, placements, overflow, TextureAtlasLayoutBackend.DALSOO_POLYGON, java.util.Map.of());
    }

    private static TextureAtlasPolygonPlacement at(final String id, final double x, final double y) {
        return new TextureAtlasPolygonPlacement(id, x, y, 0, 1.0);
    }

    @Test
    void validPlanPasses() {
        final var items = List.of(item("a", 50, 50, null, false), item("b", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("b", 60, 0)), List.of()));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void pageMismatchRejected() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(10_000, 200, List.of(at("a", 0, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("page-mismatch")));
    }

    @Test
    void scaleContractEnforced() {
        final var items = List.of(item("a", 50, 50, null, false));
        // automatic scale must never exceed 1
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE, 0),
                plan(200, 200, 1.5, List.of(at("a", 0, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("scale")));
        // a fixed requested scale must be met exactly
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE, 0.5),
                plan(200, 200, 0.7, List.of(at("a", 0, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("scale")));
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE, 0.5),
                plan(200, 200, 0.5, List.of(at("a", 0, 0)), List.of()));
        assertTrue(violations.stream().noneMatch(v -> v.code().equals("scale")), "violations: " + violations);
    }

    @Test
    void duplicatePlacementRejected() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("a", 60, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("duplicate-item")));
    }

    @Test
    void unknownAndMissingItemsRejected() {
        final var items = List.of(item("a", 50, 50, null, false));
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("ghost", 60, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("unknown-item")));
        violations = TextureAtlasPolygonPlanValidator.validate(
                items, constraints(200, 200, 0, TextureAtlasRotationMode.NONE), plan(200, 200, List.of(), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("missing-item")));
        // missing is acceptable when reported as overflow
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(), List.of("a")));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void overflowIntegrityEnforced() {
        final var items = List.of(item("a", 50, 50, null, false));
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0)), List.of("ghost")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("unknown-item")));
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0)), List.of("a")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("duplicate-item")));
    }

    @Test
    void overlapDetected() {
        final var items = List.of(item("a", 50, 50, null, false), item("b", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("b", 10, 10)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("overlap")));
    }

    @Test
    void marginEnforced() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 10, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("margin")));
    }

    @Test
    void quarterTurnsAreRelativeToIssuedAngleIncludingNegativeTurns() {
        final double a = Math.toRadians(30);
        final var issued =
                item("a", 20, 20, new double[] {Math.cos(a), Math.sin(a), -Math.sin(a), Math.cos(a), 80, 80}, true);
        for (double angle : new double[] {30, 120, -60, 210}) {
            final var violations = TextureAtlasPolygonPlanValidator.validate(
                    List.of(issued),
                    constraints(200, 200, 0, TextureAtlasRotationMode.QUARTER),
                    plan(200, 200, List.of(new TextureAtlasPolygonPlacement("a", 80, 80, angle, 1)), List.of()));
            assertTrue(violations.isEmpty(), "violations: " + violations);
        }
        final var rejected = TextureAtlasPolygonPlanValidator.validate(
                List.of(issued),
                constraints(200, 200, 0, TextureAtlasRotationMode.QUARTER),
                plan(200, 200, List.of(new TextureAtlasPolygonPlacement("a", 80, 80, 90, 1)), List.of()));
        assertTrue(rejected.stream().anyMatch(v -> v.code().equals("rotation-mode")));
    }

    @Test
    void overlappingBoxesWithDisjointConcaveInteriorsPassExactValidation() {
        final var concave = new TextureAtlasPolygonItem(
                "u",
                100,
                100,
                TextureAtlasOutline.of(
                        new double[][] {{0, 0}, {100, 0}, {100, 100}, {80, 100}, {80, 20}, {20, 20}, {20, 100}, {0, 100}
                        }),
                null,
                TextureAtlasOutlineSource.DRAW_DATA_SHAPES,
                null,
                false);
        final var small = item("small", 40, 40, null, false);
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(concave, small),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("u", 0, 0), at("small", 30, 30)), List.of()));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void rotationModeEnforced() {
        final var items = List.of(item("a", 50, 50, null, false));
        var p = new TextureAtlasPolygonPlacement("a", 100, 100, 45, 1.0);
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.QUARTER),
                plan(200, 200, List.of(p), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("rotation-mode")));
        violations = TextureAtlasPolygonPlanValidator.validate(
                items, constraints(200, 200, 0, TextureAtlasRotationMode.FREE), plan(200, 200, List.of(p), List.of()));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void declaredRotationModeCannotExceedIssuedSession() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var p = new TextureAtlasPolygonPlacement("a", 100, 100, 45, 1.0);
        // a plan produced under a caller-requested FREE must not be applied
        // when the issued session only grants QUARTER
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.QUARTER),
                new TextureAtlasPolygonPlan(
                        200,
                        200,
                        1.0,
                        List.of(p),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        java.util.Map.of("rotationMode", "FREE")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("rotation-mode")), "violations: " + violations);
    }

    @Test
    void declaredRotationModeNarrowsEffectiveCheck() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var p = new TextureAtlasPolygonPlacement("a", 100, 100, 45, 1.0);
        // declared QUARTER under an issued FREE session still rejects 45°
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.FREE),
                new TextureAtlasPolygonPlan(
                        200,
                        200,
                        1.0,
                        List.of(p),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        java.util.Map.of("rotationMode", "QUARTER")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("rotation-mode")), "violations: " + violations);
        // declared FREE under FREE accepts the arbitrary angle
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.FREE),
                new TextureAtlasPolygonPlan(
                        200,
                        200,
                        1.0,
                        List.of(p),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        java.util.Map.of("rotationMode", "FREE")));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void unknownDeclaredRotationModeRejected() {
        final var items = List.of(item("a", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 0, TextureAtlasRotationMode.FREE),
                new TextureAtlasPolygonPlan(
                        200,
                        200,
                        1.0,
                        List.of(at("a", 0, 0)),
                        List.of(),
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        java.util.Map.of("rotationMode", "DIAGONAL")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("rotation-mode")), "violations: " + violations);
    }

    @Test
    void lockedAngleMustKeepIssuedAngle() {
        final double[] matrix = {0.8660254, 0.5, -0.5, 0.8660254, 10, 10};
        final var locked = new TextureAtlasPolygonItem(
                "lk",
                40,
                40,
                TextureAtlasOutline.rect(40, 40),
                new TextureAtlasItemLayoutPolicy("lk", true, true, false, false),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                true);
        // 30 deg issued, QUARTER would normally allow 90 steps only - a 90 deg
        // placement for the locked item must fail
        var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(locked),
                constraints(200, 200, 0, TextureAtlasRotationMode.QUARTER),
                plan(200, 200, List.of(new TextureAtlasPolygonPlacement("lk", 10, 50, 90, 1.0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("locked-angle")), "violations: " + violations);
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(locked),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(new TextureAtlasPolygonPlacement("lk", 10, 50, 30, 1.0)), List.of()));
        assertTrue(violations.stream().noneMatch(v -> v.code().equals("locked-angle")), "violations: " + violations);
    }

    @Test
    void lockedScaleMustKeepIssuedScale() {
        final double[] matrix = {0.5, 0, 0, 0.5, 10, 10};
        final var locked = new TextureAtlasPolygonItem(
                "ls",
                40,
                40,
                TextureAtlasOutline.rect(40, 40),
                new TextureAtlasItemLayoutPolicy("ls", true, false, true, false),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                true);
        var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(locked),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(new TextureAtlasPolygonPlacement("ls", 50, 50, 0, 1.0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("locked-scale")), "violations: " + violations);
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(locked),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(new TextureAtlasPolygonPlacement("ls", 50, 50, 0, 0.5)), List.of()));
        assertTrue(violations.stream().noneMatch(v -> v.code().equals("locked-scale")), "violations: " + violations);
    }

    @Test
    void fixedPositionMustKeepIssuedTransform() {
        final double[] matrix = {1, 0, 0, 1, 30, 40};
        final var fixed = new TextureAtlasPolygonItem(
                "f",
                50,
                50,
                TextureAtlasOutline.rect(50, 50),
                new TextureAtlasItemLayoutPolicy("f", true, true, true, true),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                true);
        var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(fixed),
                constraints(200, 200, 0, TextureAtlasRotationMode.FREE),
                plan(200, 200, List.of(at("f", 60, 60)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("fixed-position")));
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(fixed),
                constraints(200, 200, 0, TextureAtlasRotationMode.FREE),
                plan(200, 200, List.of(at("f", 30, 40)), List.of()));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void excludedOffPageItemCannotBePlaced() {
        final var out = new TextureAtlasPolygonItem(
                "out",
                50,
                50,
                TextureAtlasOutline.rect(50, 50),
                TextureAtlasItemLayoutPolicy.excluded("out"),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                null,
                false);
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(out),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("out", 0, 0)), List.of()));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("excluded-item")));
    }

    @Test
    void excludedOnPageItemCannotOverflow() {
        final double[] matrix = {1, 0, 0, 1, 20, 20};
        final var staying = new TextureAtlasPolygonItem(
                "stay",
                50,
                50,
                TextureAtlasOutline.rect(50, 50),
                TextureAtlasItemLayoutPolicy.excluded("stay"),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                true);
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(staying),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(), List.of("stay")));
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("excluded-item")));
    }

    @Test
    void placedNonParticipantMayStay() {
        final double[] matrix = {1, 0, 0, 1, 20, 20};
        final var staying = new TextureAtlasPolygonItem(
                "stay",
                50,
                50,
                TextureAtlasOutline.rect(50, 50),
                TextureAtlasItemLayoutPolicy.excluded("stay"),
                TextureAtlasOutlineSource.BOUNDS_FALLBACK,
                matrix,
                true);
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(staying),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("stay", 20, 20)), List.of()));
        assertTrue(violations.isEmpty(), "violations: " + violations);
    }

    @Test
    void paddingEnforcedForAdjacentAndConcavePolygons() {
        final var a = item("a", 50, 50, null, false);
        final var b = item("b", 50, 50, null, false);
        // gap is 4px, padding is 6px -> must fail
        var violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(a, b),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("b", 54, 0)), List.of()),
                6);
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("overlap")), "violations: " + violations);
        // gap is 8px, padding is 6px -> must pass
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(a, b),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 0, 0), at("b", 58, 0)), List.of()),
                6);
        assertTrue(violations.isEmpty(), "violations: " + violations);

        // Concave U-shape [0..100] with notch [20..80, 20..100] and small 40x40 box inside notch at (30, 30)
        // Clearance to walls is 10px on left, right, and bottom
        final var concave = new TextureAtlasPolygonItem(
                "u",
                100,
                100,
                TextureAtlasOutline.of(
                        new double[][] {{0, 0}, {100, 0}, {100, 100}, {80, 100}, {80, 20}, {20, 20}, {20, 100}, {0, 100}
                        }),
                null,
                TextureAtlasOutlineSource.DRAW_DATA_SHAPES,
                null,
                false);
        final var small = item("small", 40, 40, null, false);
        // padding 8 < 10px clearance -> must pass
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(concave, small),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("u", 0, 0), at("small", 30, 30)), List.of()),
                8);
        assertTrue(violations.isEmpty(), "violations: " + violations);
        // padding 12 > 10px clearance -> stroke bridges the gap, must fail
        violations = TextureAtlasPolygonPlanValidator.validate(
                List.of(concave, small),
                constraints(200, 200, 0, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("u", 0, 0), at("small", 30, 30)), List.of()),
                12);
        assertTrue(violations.stream().anyMatch(v -> v.code().equals("overlap")), "violations: " + violations);
    }

    @Test
    void overlapViolationPreservesPlanOrderAndEarliestConflict() {
        // Place 'a' at x=40, 'b' at x=10 (smaller minX than 'a' so sweep order visits 'b' before 'a'),
        // 'm' violating margin, and 'c' at x=30 overlapping both 'a' and 'b'.
        final var items = List.of(
                item("a", 50, 50, null, false),
                item("b", 50, 50, null, false),
                item("m", 50, 50, null, false),
                item("c", 50, 50, null, false));
        final var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(200, 200, 5, TextureAtlasRotationMode.NONE),
                plan(200, 200, List.of(at("a", 40, 10), at("b", 10, 10), at("m", 0, 10), at("c", 30, 10)), List.of()));
        assertEquals(3, violations.size(), "violations: " + violations);
        // 'b' overlaps 'a' first in plan order (index 0)
        assertEquals("overlap", violations.get(0).code());
        assertEquals("item b overlaps a", violations.get(0).message());
        // 'm' violates margin next (index 1)
        assertEquals("margin", violations.get(1).code());
        // 'c' overlaps both 'a' and 'b', must report earliest plan-order conflict 'a' (index 2)
        assertEquals("overlap", violations.get(2).code());
        assertEquals("item c overlaps a", violations.get(2).message());
    }

    @Test
    void largePlanWithPaddingAndManyOverflowsValidatesCorrectly() {
        final int placedCount = 600;
        final int overflowCount = 500;
        final int padding = 4;
        final int cols = 25;
        final double cell = 90.0 + padding;
        final int pageSize = (int) Math.ceil((cols + 1) * cell) + 100;
        final var items = new java.util.ArrayList<TextureAtlasPolygonItem>(placedCount + overflowCount);
        final var placements = new java.util.ArrayList<TextureAtlasPolygonPlacement>(placedCount);
        final var overflow = new java.util.ArrayList<String>(overflowCount);
        for (int i = 0; i < placedCount; i++) {
            final String id = "p_" + i;
            items.add(item(id, 40, 40, null, false));
            final int col = i % cols;
            final int row = i / cols;
            placements.add(new TextureAtlasPolygonPlacement(id, 50 + col * cell, 50 + row * cell, (i % 4) * 90, 1.0));
        }
        for (int i = 0; i < overflowCount; i++) {
            final String id = "o_" + i;
            items.add(item(id, 40, 40, null, false));
            overflow.add(id);
        }

        // Valid large plan passes
        var violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(pageSize, pageSize, 4, TextureAtlasRotationMode.QUARTER),
                plan(pageSize, pageSize, placements, overflow),
                padding);
        assertTrue(violations.isEmpty(), "violations: " + violations);

        // Removing one overflow entry reports missing-item
        final var truncatedOverflow = overflow.subList(0, overflowCount - 1);
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(pageSize, pageSize, 4, TextureAtlasRotationMode.QUARTER),
                plan(pageSize, pageSize, placements, truncatedOverflow),
                padding);
        assertEquals(1, violations.size(), "violations: " + violations);
        assertEquals("missing-item", violations.get(0).code());

        // Injecting an overlap on the last placement reports overlap with p_0
        final var overlappingPlacements = new java.util.ArrayList<>(placements);
        overlappingPlacements.set(
                placedCount - 1, new TextureAtlasPolygonPlacement("p_" + (placedCount - 1), 52, 52, 0, 1.0));
        violations = TextureAtlasPolygonPlanValidator.validate(
                items,
                constraints(pageSize, pageSize, 4, TextureAtlasRotationMode.QUARTER),
                plan(pageSize, pageSize, overlappingPlacements, overflow),
                padding);
        assertEquals(1, violations.size(), "violations: " + violations);
        assertEquals("overlap", violations.get(0).code());
        assertEquals(
                "item p_" + (placedCount - 1) + " overlaps p_0",
                violations.get(0).message());
    }
}
