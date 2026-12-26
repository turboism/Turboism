package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ParameterMappingValidatorTest {

    @Test
    void reportsValidWhenAllObjectsStayWithinRecommendedLimit() {
        final ParameterId p1 = new ParameterId("ParamAngleX");
        final ParameterId p2 = new ParameterId("ParamAngleY");
        final CubismModel model = proxyModel(
                List.of(proxyParameter(p1), proxyParameter(p2)),
                List.of(proxyDrawable("ArtMesh1", List.of(p1, p2))),
                List.of(proxyWarp("D_Head", List.of(p1))));

        final ParameterMappingReport report = model.validateParameterMappings();
        assertTrue(report.isValid());
        assertEquals(2, report.checkedObjectCount());
        assertEquals(ParameterMappingValidator.DEFAULT_MAX_PARAMETERS_PER_OBJECT, report.maxRecommendedParameters());
        assertEquals(0, report.issueCount());
        assertTrue(report.issues().isEmpty());
    }

    @Test
    void flagsExcessiveUnknownAndDuplicateParameterBindings() {
        final ParameterId p1 = new ParameterId("ParamAngleX");
        final ParameterId p2 = new ParameterId("ParamAngleY");
        final ParameterId p3 = new ParameterId("ParamAngleZ");
        final ParameterId unknown = new ParameterId("ParamMissing");

        final Drawable excessiveMesh = proxyDrawable("ArtMesh_3Params", List.of(p1, p2, p3));
        final WarpDeformer duplicateWarp = proxyWarp("D_Dup", List.of(p1, p1));
        final RotationDeformer unknownRot = proxyRotation("D_Unknown", List.of(p1, unknown));

        final CubismModel model = proxyModel(
                List.of(proxyParameter(p1), proxyParameter(p2), proxyParameter(p3)),
                List.of(excessiveMesh),
                List.of(duplicateWarp, unknownRot));

        final ParameterMappingReport report = ParameterMappingValidator.validateAll(model);
        assertFalse(report.isValid());
        assertEquals(3, report.checkedObjectCount());
        assertEquals(3, report.issueCount());

        assertTrue(report.issues().stream()
                .anyMatch(i -> i.kind() == ParameterMappingIssue.IssueKind.EXCESSIVE_PARAMETER_BINDINGS
                        && "art_mesh".equals(i.objectKind())
                        && "ArtMesh_3Params".equals(i.objectId())));
        assertTrue(report.issues().stream()
                .anyMatch(i -> i.kind() == ParameterMappingIssue.IssueKind.DUPLICATE_PARAMETER_BINDING
                        && "warp_deformer".equals(i.objectKind())
                        && "D_Dup".equals(i.objectId())));
        assertTrue(report.issues().stream()
                .anyMatch(i -> i.kind() == ParameterMappingIssue.IssueKind.UNKNOWN_PARAMETER_REFERENCE
                        && "rotation_deformer".equals(i.objectKind())
                        && "D_Unknown".equals(i.objectId())));
    }

    @Test
    void rejectsNonPositiveMaxRecommendedParameters() {
        final CubismModel model = proxyModel(List.of(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> ParameterMappingValidator.validateAll(model, 0));
    }

    private static Parameter proxyParameter(final ParameterId id) {
        return (Parameter) Proxy.newProxyInstance(
                Parameter.class.getClassLoader(),
                new Class<?>[] {Parameter.class},
                (proxy, method, args) -> "id".equals(method.getName()) ? id : null);
    }

    private static Drawable proxyDrawable(final String id, final List<ParameterId> parameterIds) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static WarpDeformer proxyWarp(final String id, final List<ParameterId> parameterIds) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static RotationDeformer proxyRotation(final String id, final List<ParameterId> parameterIds) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismModel proxyModel(
            final List<Parameter> parameters, final List<Drawable> drawables, final List<Deformer> deformers) {
        final Parameters parameterCollection = (Parameters) Proxy.newProxyInstance(
                Parameters.class.getClassLoader(),
                new Class<?>[] {Parameters.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? parameters : List.of());
        final Drawables drawableCollection = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(),
                new Class<?>[] {Drawables.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? drawables : List.of());
        final Deformers deformerCollection = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? deformers : List.of());
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    return switch (method.getName()) {
                        case "parameters" -> parameterCollection;
                        case "drawables" -> drawableCollection;
                        case "deformers" -> deformerCollection;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}
