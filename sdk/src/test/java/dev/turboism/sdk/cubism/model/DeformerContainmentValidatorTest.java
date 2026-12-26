package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DeformerContainmentValidatorTest {

    private static WarpEvaluationSnapshot unitSquareWarp(final String id) {
        // 1x1 grid -> 2x2 = 4 control points covering [0, 10] x [0, 10]
        final List<Point2> pts =
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f), new Point2(10f, 10f));
        return new WarpEvaluationSnapshot(
                new DeformerId(id), id, 1, 1, false, pts, pts, Optional.empty(), true, false, true, true);
    }

    @Test
    void reportsNoViolationsWhenAllChildPointsAreInsideOrOnBoundary() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        final DeformerContainmentReport report = DeformerContainmentValidator.validateChildPoints(
                parent,
                "art_mesh",
                "ArtMesh1",
                List.of(new Point2(5f, 5f), new Point2(0f, 0f), new Point2(10f, 10f), new Point2(10f, 5f)),
                10);

        assertTrue(report.contained());
        assertEquals(new DeformerId("D_Parent"), report.parentDeformerId());
        assertEquals(1, report.checkedChildCount());
        assertEquals(4, report.checkedVertexCount());
        assertEquals(0, report.outOfBoundsVertexCount());
        assertTrue(report.violations().isEmpty());
    }

    @Test
    void reportsViolationsWithDistanceAndRespectsMaxViolationsCap() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        final DeformerContainmentReport report = DeformerContainmentValidator.validateChildPoints(
                parent,
                "art_mesh",
                "ArtMesh1",
                List.of(new Point2(5f, 5f), new Point2(12f, 5f), new Point2(-3f, 5f), new Point2(5f, 15f)),
                2);

        assertFalse(report.contained());
        assertEquals(4, report.checkedVertexCount());
        assertEquals(3, report.outOfBoundsVertexCount());
        assertEquals(2, report.violations().size());

        final DeformerContainmentViolation first = report.violations().get(0);
        assertEquals("art_mesh", first.childKind());
        assertEquals("ArtMesh1", first.childId());
        assertEquals(1, first.vertexIndex());
        assertEquals(2.0, first.distanceOutside(), 1e-4);

        final DeformerContainmentViolation second = report.violations().get(1);
        assertEquals(2, second.vertexIndex());
        assertEquals(3.0, second.distanceOutside(), 1e-4);
    }

    @Test
    void handlesNonRectangularShearedWarpDeformer() {
        // Parallelogram: (0,0), (10,0), (5,10), (15,10)
        final List<Point2> pts =
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(5f, 10f), new Point2(15f, 10f));
        final WarpEvaluationSnapshot parent = new WarpEvaluationSnapshot(
                new DeformerId("D_Shear"), "D_Shear", 1, 1, false, pts, pts, Optional.empty(), true, false, true, true);

        final DeformerContainmentReport inside = DeformerContainmentValidator.validateChildPoints(
                parent, "warp_deformer", "D_Child", List.of(new Point2(12f, 8f)), 10);
        assertTrue(inside.contained());

        // (1, 9) is inside the AABB [0,15]x[0,10], but outside the sheared parallelogram
        final DeformerContainmentReport outside = DeformerContainmentValidator.validateChildPoints(
                parent, "warp_deformer", "D_Child", List.of(new Point2(1f, 9f)), 10);
        assertFalse(outside.contained());
        assertEquals(1, outside.outOfBoundsVertexCount());
        assertTrue(outside.violations().get(0).distanceOutside() > 1.0);
    }

    @Test
    void rejectsNonPositiveMaxViolations() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformerContainmentValidator.validateChildPoints(parent, "art_mesh", "ArtMesh1", List.of(), 0));
    }

    @Test
    void validateDeformersDetectsMissingParentCycleExcessiveDepthInvalidGridAndContainment() {
        final WarpDeformer validParent = proxyWarp(
                "D_Root", Optional.empty(), unitSquareWarp("D_Root"));
        final WarpDeformer missingParent = proxyWarp(
                "D_Orphan", Optional.of(new DeformerId("D_DoesNotExist")), unitSquareWarp("D_Orphan"));
        final WarpDeformer cycleA = proxyWarp(
                "D_CycleA", Optional.of(new DeformerId("D_CycleB")), unitSquareWarp("D_CycleA"));
        final WarpDeformer cycleB = proxyWarp(
                "D_CycleB", Optional.of(new DeformerId("D_CycleA")), unitSquareWarp("D_CycleB"));

        // Build a 17-deep chain under D_Root (exceeds DEFAULT_MAX_HIERARCHY_DEPTH = 16)
        final java.util.List<Deformer> allDeformers = new java.util.ArrayList<>();
        allDeformers.add(validParent);
        allDeformers.add(missingParent);
        allDeformers.add(cycleA);
        allDeformers.add(cycleB);

        String prev = "D_Root";
        for (int i = 1; i <= DeformerContainmentValidator.DEFAULT_MAX_HIERARCHY_DEPTH + 1; i++) {
            final String id = "D_Depth_" + i;
            allDeformers.add(proxyRotation(id, Optional.of(new DeformerId(prev))));
            prev = id;
        }

        // Child ArtMesh under D_Root with one vertex outside [0,10]x[0,10]
        final ArtMeshEvaluationSnapshot childEval = new ArtMeshEvaluationSnapshot(
                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMesh_Out"),
                "ArtMesh_Out",
                Optional.of(new ArtMeshEvaluationSnapshot.Form(
                        List.of(new Point2(5f, 5f), new Point2(14f, 5f)), 500, "CANVAS", true)),
                new ArtMeshEvaluationSnapshot.ParameterState(1, List.of()),
                new ArtMeshEvaluationSnapshot.ParameterState(1, List.of()),
                0L);
        final Drawable outChild = proxyDrawable("ArtMesh_Out", Optional.of(new DeformerId("D_Root")), childEval);

        final List<WarpDeformer> warps = allDeformers.stream()
                .filter(WarpDeformer.class::isInstance)
                .map(WarpDeformer.class::cast)
                .toList();
        final List<RotationDeformer> rotations = allDeformers.stream()
                .filter(RotationDeformer.class::isInstance)
                .map(RotationDeformer.class::cast)
                .toList();

        final CubismModel model = proxyModel(allDeformers, warps, rotations, List.of(outChild));
        final DeformerValidationReport report = model.validateDeformers();

        assertFalse(report.isValid());
        assertEquals(allDeformers.size(), report.checkedDeformerCount());
        assertEquals(1, report.totalOutOfBoundsVertexCount());
        assertTrue(report.hierarchyIssues().stream()
                .anyMatch(i -> i.kind() == DeformerHierarchyIssue.IssueKind.MISSING_PARENT
                        && i.deformerId().value().equals("D_Orphan")));
        assertTrue(report.hierarchyIssues().stream()
                .anyMatch(i -> i.kind() == DeformerHierarchyIssue.IssueKind.PARENT_CYCLE
                        && i.deformerId().value().equals("D_CycleA")));
        assertTrue(report.hierarchyIssues().stream()
                .anyMatch(i -> i.kind() == DeformerHierarchyIssue.IssueKind.EXCESSIVE_DEPTH
                        && i.deformerId().value().equals("D_Depth_17")));
        assertTrue(report.totalIssueCount() >= 4);
    }

    @Test
    void validateDeformersReturnsValidReportForCleanModel() {
        final WarpDeformer root = proxyWarp("D_Root", Optional.empty(), unitSquareWarp("D_Root"));
        final CubismModel model = proxyModel(List.of(root), List.of(root), List.of(), List.of());

        final DeformerValidationReport report = DeformerContainmentValidator.validateDeformers(model);
        assertTrue(report.isValid());
        assertEquals(1, report.checkedDeformerCount());
        assertEquals(0, report.totalIssueCount());
        assertEquals(0, report.totalOutOfBoundsVertexCount());
        assertTrue(report.hierarchyIssues().isEmpty());
    }

    private static WarpDeformer proxyWarp(
            final String id, final Optional<DeformerId> parentId, final WarpEvaluationSnapshot snap) {
        return (WarpDeformer) java.lang.reflect.Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "parentDeformerId" -> parentId;
                    case "evaluationSnapshot" -> snap;
                    case "toString" -> "Warp(" + id + ")";
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static RotationDeformer proxyRotation(final String id, final Optional<DeformerId> parentId) {
        final RotationDeformerForm form = new RotationDeformerForm(0f, 5f, 5f, 1f, false, false);
        final RotationEvaluationSnapshot snap = new RotationEvaluationSnapshot(
                new DeformerId(id), id, 0f, form, form, Optional.empty(), true, false, false, false);
        return (RotationDeformer) java.lang.reflect.Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "parentDeformerId" -> parentId;
                    case "evaluationSnapshot" -> snap;
                    case "toString" -> "Rotation(" + id + ")";
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Drawable proxyDrawable(
            final String id, final Optional<DeformerId> parentId, final ArtMeshEvaluationSnapshot eval) {
        return (Drawable) java.lang.reflect.Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new dev.turboism.sdk.cubism.id.ArtMeshId(id);
                    case "parentDeformerId" -> parentId;
                    case "evaluationSnapshot" -> eval;
                    case "toString" -> "Drawable(" + id + ")";
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismModel proxyModel(
            final List<Deformer> deformers,
            final List<WarpDeformer> warps,
            final List<RotationDeformer> rotations,
            final List<Drawable> drawables) {
        final Deformers deformerCollection = (Deformers) java.lang.reflect.Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? deformers : List.of());
        final WarpDeformers warpCollection = (WarpDeformers) java.lang.reflect.Proxy.newProxyInstance(
                WarpDeformers.class.getClassLoader(),
                new Class<?>[] {WarpDeformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? warps : List.of());
        final RotationDeformers rotationCollection = (RotationDeformers) java.lang.reflect.Proxy.newProxyInstance(
                RotationDeformers.class.getClassLoader(),
                new Class<?>[] {RotationDeformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? rotations : List.of());
        final Drawables drawableCollection = (Drawables) java.lang.reflect.Proxy.newProxyInstance(
                Drawables.class.getClassLoader(),
                new Class<?>[] {Drawables.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? drawables : List.of());
        return (CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "deformers" -> deformerCollection;
                    case "warpDeformers" -> warpCollection;
                    case "rotationDeformers" -> rotationCollection;
                    case "drawables" -> drawableCollection;
                    default -> {
                        if (method.isDefault()) {
                            yield java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                        }
                        throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
}
