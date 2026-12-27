package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AuthoringSnapshotValidationTest {

    private static final ParameterId PARAM_ID = new ParameterId("ParamAngleX");
    private static final List<Point2> WARP_POINTS =
            List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1), new Point2(1, 1));
    private static final RotationDeformerForm ROTATION_FORM_VALUE =
            new RotationDeformerForm(0.0f, 0.0f, 0.0f, 1.0f, false, false);

    @Test
    void validatorHelpersEnforceBasicValuesAndAxisRange() {
        assertEquals("abc", AuthoringSnapshotValidation.requireIdentity("abc"));
        assertEquals(
                "identity must not be blank",
                assertThrows(IllegalArgumentException.class, () -> AuthoringSnapshotValidation.requireIdentity("   "))
                        .getMessage());
        assertEquals(
                "blank Rotation identity",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.requireIdentity(
                                        "", AuthoringSnapshotValidation.Messages.ROTATION))
                        .getMessage());
        assertThrows(NullPointerException.class, () -> AuthoringSnapshotValidation.requireIdentity(null));

        assertEquals(Optional.empty(), AuthoringSnapshotValidation.normalizeOptional(Optional.empty(), "ref"));
        assertEquals(Optional.empty(), AuthoringSnapshotValidation.normalizeOptional(Optional.of("   "), "ref"));
        assertEquals(Optional.of("guid"), AuthoringSnapshotValidation.normalizeOptional(Optional.of(" guid "), "ref"));
        assertEquals(
                "ref",
                assertThrows(
                                NullPointerException.class,
                                () -> AuthoringSnapshotValidation.normalizeOptional(null, "ref"))
                        .getMessage());

        AuthoringSnapshotValidation.requireFinite(0.0f);
        assertEquals(
                "value must be finite",
                assertThrows(IllegalArgumentException.class, () -> AuthoringSnapshotValidation.requireFinite(Float.NaN))
                        .getMessage());
        assertEquals(
                "nonfinite Warp value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.requireFinite(
                                        Float.POSITIVE_INFINITY, AuthoringSnapshotValidation.Messages.WARP))
                        .getMessage());

        AuthoringSnapshotValidation.requireForm(Set.of("f1"), "f1");
        assertEquals(
                "missing stored form: f2",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.requireForm(Set.of("f1"), "f2"))
                        .getMessage());
        assertEquals(
                "missing Glue form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.requireForm(
                                        Set.of("f1"), "f2", AuthoringSnapshotValidation.Messages.GLUE))
                        .getMessage());

        final var mutableKeys = new ArrayList<>(List.of(-1.0f, 0.0f, 1.0f));
        final List<Float> copied =
                AuthoringSnapshotValidation.validateAxis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, mutableKeys);
        mutableKeys.clear();
        assertEquals(List.of(-1.0f, 0.0f, 1.0f), copied);
        assertThrows(UnsupportedOperationException.class, copied::clear);

        assertEquals(
                "invalid parameter range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.validateAxis(
                                        "p1", PARAM_ID, 1.0f, 0.0f, 2.0f, List.of()))
                        .getMessage());
        assertEquals(
                "invalid Glue axis range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.validateAxis(
                                        "p1",
                                        PARAM_ID,
                                        0.0f,
                                        2.0f,
                                        1.0f,
                                        List.of(),
                                        AuthoringSnapshotValidation.Messages.GLUE))
                        .getMessage());
        assertEquals(
                "nonfinite Rotation value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> AuthoringSnapshotValidation.validateAxis(
                                        "p1",
                                        PARAM_ID,
                                        -1.0f,
                                        0.0f,
                                        1.0f,
                                        List.of(Float.NaN),
                                        AuthoringSnapshotValidation.Messages.ROTATION))
                        .getMessage());
        assertEquals(
                "keys",
                assertThrows(
                                NullPointerException.class,
                                () -> AuthoringSnapshotValidation.validateAxis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, null))
                        .getMessage());
    }

    @Test
    void aliasAuthoringSnapshotEnforcesAllInvariantsAndNormalizesReferenceGuid() {
        final var axis = new AliasAuthoringSnapshot.Axis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, List.of(-1.0f, 0.0f));
        final var form =
                new AliasAuthoringSnapshot.Form("f1", 1.0f, Optional.empty(), Optional.empty(), Optional.empty());
        final var cell =
                new AliasAuthoringSnapshot.Cell("f1", List.of(new AliasAuthoringSnapshot.Coordinate("p1", 0.0f)));
        final var morph = new AliasAuthoringSnapshot.MorphKey("m1", "f1", Optional.of(0.5f));

        final var valid = new AliasAuthoringSnapshot(
                new AliasId("alias"),
                "src",
                Optional.of("  ref-1  "),
                true,
                List.of(axis),
                List.of(cell),
                List.of(form),
                List.of(morph));
        assertEquals(Optional.of("ref-1"), valid.referenceObjectGuid());

        final var blankRef = new AliasAuthoringSnapshot(
                new AliasId("alias"),
                "src",
                Optional.of("   "),
                false,
                List.of(axis),
                List.of(cell),
                List.of(form),
                List.of());
        assertEquals(Optional.empty(), blankRef.referenceObjectGuid());

        assertEquals(
                "duplicate axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "duplicate form GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: f1",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "unknown or duplicate cell dimension",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(new AliasAuthoringSnapshot.Cell(
                                                "f1", List.of(new AliasAuthoringSnapshot.Coordinate("p2", 0.0f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "cell coordinate is not a declared key",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(new AliasAuthoringSnapshot.Cell(
                                                "f1", List.of(new AliasAuthoringSnapshot.Coordinate("p1", 1.0f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "incomplete cell coordinates",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(new AliasAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: missing",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot(
                                        new AliasId("alias"),
                                        "src",
                                        Optional.empty(),
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of(new AliasAuthoringSnapshot.MorphKey(
                                                "m1", "missing", Optional.empty()))))
                        .getMessage());
        assertEquals(
                "invalid parameter range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new AliasAuthoringSnapshot.Axis("p1", PARAM_ID, 2.0f, 0.0f, 1.0f, List.of()))
                        .getMessage());
    }

    @Test
    void partAuthoringSnapshotEnforcesAllInvariants() {
        final var axis = new PartAuthoringSnapshot.Axis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, List.of(0.0f));
        final var form =
                new PartAuthoringSnapshot.Form("f1", 0.75f, Optional.empty(), Optional.empty(), Optional.empty());
        final var cell =
                new PartAuthoringSnapshot.Cell("f1", List.of(new PartAuthoringSnapshot.Coordinate("p1", 0.0f)));
        final var morph = new PartAuthoringSnapshot.MorphKey("m1", "f1", Optional.empty());

        final var valid = new PartAuthoringSnapshot(
                new PartId("part"), "src", true, List.of(axis), List.of(cell), List.of(form), List.of(morph));
        assertEquals(1, valid.cells().size());

        assertEquals(
                "duplicate axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "duplicate form GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: f1",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "unknown or duplicate cell dimension",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(new PartAuthoringSnapshot.Cell(
                                                "f1",
                                                List.of(
                                                        new PartAuthoringSnapshot.Coordinate("p1", 0.0f),
                                                        new PartAuthoringSnapshot.Coordinate("p1", 0.0f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "cell coordinate is not a declared key",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(new PartAuthoringSnapshot.Cell(
                                                "f1", List.of(new PartAuthoringSnapshot.Coordinate("p1", 1.0f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "incomplete cell coordinates",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(new PartAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: bad",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot(
                                        new PartId("part"),
                                        "src",
                                        true,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of(new PartAuthoringSnapshot.MorphKey("m1", "bad", Optional.of(1.0f)))))
                        .getMessage());
        assertEquals(
                "identity must not be blank",
                assertThrows(IllegalArgumentException.class, () -> new PartAuthoringSnapshot.Coordinate(" ", 0.0f))
                        .getMessage());
        assertEquals(
                "value must be finite",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new PartAuthoringSnapshot.Form(
                                        "f1", Float.NaN, Optional.empty(), Optional.empty(), Optional.empty()))
                        .getMessage());
    }

    @Test
    void artPathAuthoringSnapshotEnforcesAllInvariantsAndNormalizesOptionals() {
        final var axis = new ArtPathAuthoringSnapshot.Axis("p1", PARAM_ID, 0.0f, 0.5f, 1.0f, List.of(0.0f, 1.0f));
        final var form = new ArtPathAuthoringSnapshot.Form("f1", List.of(ArtPathPoint.of(0.0f, 0.0f)), 10);
        final var cell =
                new ArtPathAuthoringSnapshot.Cell("f1", List.of(new ArtPathAuthoringSnapshot.Coordinate("p1", 0.0f)));
        final var morph = new ArtPathAuthoringSnapshot.MorphKey("m1", "f1", Optional.of(1.0f));

        final var valid = new ArtPathAuthoringSnapshot(
                new ArtPathId("path"),
                "src",
                true,
                Optional.of(" brush "),
                Optional.of("   "),
                List.of(axis),
                List.of(cell),
                List.of(form),
                List.of(morph));
        assertEquals(Optional.of("brush"), valid.brushGuid());
        assertEquals(Optional.empty(), valid.curveType());

        assertEquals(
                "duplicate axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "duplicate form GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: f1",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "unknown or duplicate cell dimension",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(new ArtPathAuthoringSnapshot.Cell(
                                                "f1", List.of(new ArtPathAuthoringSnapshot.Coordinate("other", 0.0f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "cell coordinate is not a declared key",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(new ArtPathAuthoringSnapshot.Cell(
                                                "f1", List.of(new ArtPathAuthoringSnapshot.Coordinate("p1", 0.5f)))),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "incomplete cell coordinates",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(new ArtPathAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "missing stored form: missing",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot(
                                        new ArtPathId("path"),
                                        "src",
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form),
                                        List.of(new ArtPathAuthoringSnapshot.MorphKey(
                                                "m1", "missing", Optional.empty()))))
                        .getMessage());
        assertEquals(
                "invalid parameter range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new ArtPathAuthoringSnapshot.Axis("p1", PARAM_ID, 0.0f, -1.0f, 1.0f, List.of()))
                        .getMessage());
    }

    @Test
    void glueAuthoringSnapshotPreservesDomainPrefixedMessagesAndSpecificChecks() {
        final var axis = new GlueAuthoringSnapshot.Axis("p1", PARAM_ID, 0.0f, 0.0f, 1.0f, List.of(0.0f, 1.0f));
        final var form = new GlueAuthoringSnapshot.Form("f1", 0.5f);
        final var cell =
                new GlueAuthoringSnapshot.Cell("f1", List.of(new GlueAuthoringSnapshot.Coordinate("p1", 0.0f)));

        final var valid = new GlueAuthoringSnapshot(
                new GlueId("glue"),
                "src",
                "a",
                "b",
                List.of(1L, 2L),
                List.of(0.5f, 0.5f),
                List.of(axis),
                List.of(cell),
                List.of(form));
        assertEquals(1, valid.forms().size());

        assertEquals(
                "blank Glue identity",
                assertThrows(IllegalArgumentException.class, () -> new GlueAuthoringSnapshot.Form(" ", 0.5f))
                        .getMessage());
        assertEquals(
                "nonfinite Glue value",
                assertThrows(IllegalArgumentException.class, () -> new GlueAuthoringSnapshot.Form("f1", Float.NaN))
                        .getMessage());
        assertEquals(
                "nonfinite Glue value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(1L, 2L),
                                        List.of(Float.POSITIVE_INFINITY, 0.5f),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "Glue vertex bindings and weights must have matching even lengths",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(1L),
                                        List.of(0.5f),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "invalid Glue axis range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot.Axis("p1", PARAM_ID, 1.0f, 0.0f, 2.0f, List.of()))
                        .getMessage());
        assertEquals(
                "duplicate Glue axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(),
                                        List.of(),
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "duplicate Glue form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(),
                                        List.of(),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form)))
                        .getMessage());
        assertEquals(
                "missing Glue form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(),
                                        List.of(),
                                        List.of(axis),
                                        List.of(cell),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "invalid Glue cell coordinate",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(),
                                        List.of(),
                                        List.of(axis),
                                        List.of(new GlueAuthoringSnapshot.Cell(
                                                "f1", List.of(new GlueAuthoringSnapshot.Coordinate("p1", 0.5f)))),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "incomplete Glue cell",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new GlueAuthoringSnapshot(
                                        new GlueId("glue"),
                                        "src",
                                        "a",
                                        "b",
                                        List.of(),
                                        List.of(),
                                        List.of(axis),
                                        List.of(new GlueAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form)))
                        .getMessage());
    }

    @Test
    void rotationAuthoringSnapshotPreservesDomainPrefixedMessagesAndBudgetCheck() {
        final var axis = new RotationAuthoringSnapshot.Axis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, List.of(0.0f));
        final var form = new RotationAuthoringSnapshot.Form("f1", ROTATION_FORM_VALUE);
        final var cell =
                new RotationAuthoringSnapshot.Cell("f1", List.of(new RotationAuthoringSnapshot.Coordinate("p1", 0.0f)));

        final var valid = new RotationAuthoringSnapshot(
                new DeformerId("rot"), "src", 15.0f, List.of(axis), List.of(cell), List.of(form));
        assertEquals(15.0f, valid.baseAngle());

        assertEquals(
                "blank Rotation identity",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot.Form(" ", ROTATION_FORM_VALUE))
                        .getMessage());
        assertEquals(
                "nonfinite Rotation value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"),
                                        "src",
                                        Float.NaN,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "nonfinite Rotation value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot.Form(
                                        "f1", ROTATION_FORM_VALUE, Optional.of(Float.NEGATIVE_INFINITY)))
                        .getMessage());
        assertEquals(
                "invalid Rotation axis range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot.Axis("p1", PARAM_ID, 0.0f, 2.0f, 1.0f, List.of()))
                        .getMessage());
        assertEquals(
                "duplicate Rotation axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"),
                                        "src",
                                        0.0f,
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "duplicate Rotation form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"),
                                        "src",
                                        0.0f,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form)))
                        .getMessage());
        assertEquals(
                "missing Rotation form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"), "src", 0.0f, List.of(axis), List.of(cell), List.of()))
                        .getMessage());
        assertEquals(
                "invalid Rotation cell coordinate",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"),
                                        "src",
                                        0.0f,
                                        List.of(axis),
                                        List.of(new RotationAuthoringSnapshot.Cell(
                                                "f1", List.of(new RotationAuthoringSnapshot.Coordinate("p2", 0.0f)))),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "incomplete Rotation cell",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new RotationAuthoringSnapshot(
                                        new DeformerId("rot"),
                                        "src",
                                        0.0f,
                                        List.of(axis),
                                        List.of(new RotationAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form)))
                        .getMessage());
    }

    @Test
    void warpAuthoringSnapshotPreservesDomainPrefixedMessagesAndGridSizeCheck() {
        final var axis = new WarpAuthoringSnapshot.Axis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, List.of(0.0f));
        final var form = new WarpAuthoringSnapshot.Form("f1", WARP_POINTS);
        final var cell =
                new WarpAuthoringSnapshot.Cell("f1", List.of(new WarpAuthoringSnapshot.Coordinate("p1", 0.0f)));

        final var valid = new WarpAuthoringSnapshot(
                new DeformerId("warp"), "src", 1, 1, false, List.of(axis), List.of(cell), List.of(form));
        assertEquals(1, valid.forms().size());

        assertEquals(
                "blank Warp identity",
                assertThrows(IllegalArgumentException.class, () -> new WarpAuthoringSnapshot.Form(" ", WARP_POINTS))
                        .getMessage());
        assertEquals(
                "nonfinite Warp value",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot.Form(
                                        "f1", WARP_POINTS, Optional.of(Float.POSITIVE_INFINITY)))
                        .getMessage());
        assertEquals(
                "positive Warp grid required",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        0,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "invalid Warp axis range",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot.Axis("p1", PARAM_ID, 1.0f, 0.0f, 2.0f, List.of()))
                        .getMessage());
        assertEquals(
                "duplicate Warp axis GUID",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis, axis),
                                        List.of(cell),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "duplicate Warp form or wrong grid size",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of(form, form)))
                        .getMessage());
        assertEquals(
                "duplicate Warp form or wrong grid size",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(),
                                        List.of(new WarpAuthoringSnapshot.Form("f1", List.of()))))
                        .getMessage());
        assertEquals(
                "missing Warp form",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(cell),
                                        List.of()))
                        .getMessage());
        assertEquals(
                "invalid Warp cell coordinate",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(new WarpAuthoringSnapshot.Cell(
                                                "f1", List.of(new WarpAuthoringSnapshot.Coordinate("p1", 1.0f)))),
                                        List.of(form)))
                        .getMessage());
        assertEquals(
                "incomplete Warp cell",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> new WarpAuthoringSnapshot(
                                        new DeformerId("warp"),
                                        "src",
                                        1,
                                        1,
                                        false,
                                        List.of(axis),
                                        List.of(new WarpAuthoringSnapshot.Cell("f1", List.of())),
                                        List.of(form)))
                        .getMessage());
    }

    @Test
    void artMeshAuthoringSnapshotAlsoConstructsValidSnapshot() {
        final var geometry = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1)),
                List.of(0, 1, 2));
        final var axis = new ArtMeshAuthoringSnapshot.Axis("p1", PARAM_ID, -1.0f, 0.0f, 1.0f, List.of(0.0f));
        final var form = new ArtMeshAuthoringSnapshot.Form("f1", geometry.positions(), 1);
        final var cell =
                new ArtMeshAuthoringSnapshot.Cell("f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("p1", 0.0f)));
        final var morph = new ArtMeshAuthoringSnapshot.MorphKey("m1", "f1", Optional.of(0.0f));

        final var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("mesh"), "src", geometry, List.of(axis), List.of(cell), List.of(form), List.of(morph));
        assertEquals(1, snapshot.forms().size());
        assertEquals(1, snapshot.morphKeys().size());
    }
}
