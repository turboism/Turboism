package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Pure read-only, headless validator for Cubism parameter-to-object bindings.
 *
 * <p>Mirrors the core rules of Cubism Editor's native parameter-mapping validation dialog (flagging
 * objects bound to 3 or more parameters, plus unknown or duplicate parameter bindings) without
 * opening any Swing UI or mutating model state.</p>
 */
@CubismEditor(from = "5.0.00")
public final class ParameterMappingValidator {

    /**
     * Default maximum recommended bound parameter count per object; objects with strictly more
     * bindings (3 or more) are flagged, matching Cubism Editor's native validation dialog.
     */
    public static final int DEFAULT_MAX_PARAMETERS_PER_OBJECT = 2;

    private ParameterMappingValidator() {}

    /**
     * Validates parameter bindings for all drawables and deformers in {@code model} using
     * {@link #DEFAULT_MAX_PARAMETERS_PER_OBJECT}.
     *
     * @param model the active Cubism model
     * @return immutable parameter-mapping validation report
     */
    public static ParameterMappingReport validateAll(final CubismModel model) {
        return validateAll(model, DEFAULT_MAX_PARAMETERS_PER_OBJECT);
    }

    /**
     * Validates parameter bindings for all drawables and deformers in {@code model}.
     *
     * @param model the active Cubism model
     * @param maxRecommendedParameters maximum recommended bound parameter count per object (must be positive)
     * @return immutable parameter-mapping validation report
     */
    public static ParameterMappingReport validateAll(final CubismModel model, final int maxRecommendedParameters) {
        Objects.requireNonNull(model, "model");
        if (maxRecommendedParameters < 1) {
            throw new IllegalArgumentException("maxRecommendedParameters must be positive");
        }

        final Set<ParameterId> knownParameters = new HashSet<>();
        for (final Parameter parameter : model.parameters().all()) {
            knownParameters.add(parameter.id());
        }

        final List<ParameterMappingIssue> issues = new ArrayList<>();
        int checkedObjects = 0;

        for (final Drawable drawable : model.drawables().all()) {
            checkedObjects++;
            validateBindings(
                    "art_mesh",
                    drawable.id().value(),
                    readParameterIds(drawable),
                    knownParameters,
                    maxRecommendedParameters,
                    issues);
        }

        for (final Deformer deformer : model.deformers().all()) {
            checkedObjects++;
            final String kind = deformer instanceof WarpDeformer
                    ? "warp_deformer"
                    : deformer instanceof RotationDeformer ? "rotation_deformer" : "deformer";
            validateBindings(
                    kind,
                    deformer.id().value(),
                    readParameterIds(deformer),
                    knownParameters,
                    maxRecommendedParameters,
                    issues);
        }

        return new ParameterMappingReport(checkedObjects, maxRecommendedParameters, List.copyOf(issues));
    }

    private static List<ParameterId> readParameterIds(final Drawable drawable) {
        try {
            final List<ParameterId> ids = drawable.parameterIds();
            return ids == null ? List.of() : ids;
        } catch (final UnsupportedOperationException unsupported) {
            return List.of();
        }
    }

    private static List<ParameterId> readParameterIds(final Deformer deformer) {
        try {
            final List<ParameterId> ids = deformer.parameterIds();
            return ids == null ? List.of() : ids;
        } catch (final UnsupportedOperationException unsupported) {
            return List.of();
        }
    }

    private static void validateBindings(
            final String objectKind,
            final String objectId,
            final List<ParameterId> boundIds,
            final Set<ParameterId> knownParameters,
            final int maxRecommendedParameters,
            final List<ParameterMappingIssue> issues) {
        if (boundIds.isEmpty()) {
            return;
        }
        final Set<ParameterId> seen = new LinkedHashSet<>();
        final Set<ParameterId> duplicates = new LinkedHashSet<>();
        final List<ParameterId> unknown = new ArrayList<>();
        for (final ParameterId id : boundIds) {
            if (!seen.add(id)) {
                duplicates.add(id);
            }
            if (!knownParameters.contains(id)) {
                unknown.add(id);
            }
        }
        if (seen.size() > maxRecommendedParameters) {
            issues.add(new ParameterMappingIssue(
                    ParameterMappingIssue.IssueKind.EXCESSIVE_PARAMETER_BINDINGS,
                    objectKind,
                    objectId,
                    boundIds,
                    "Bound to " + seen.size() + " parameters (recommended maximum: " + maxRecommendedParameters + ")"));
        }
        if (!duplicates.isEmpty()) {
            issues.add(new ParameterMappingIssue(
                    ParameterMappingIssue.IssueKind.DUPLICATE_PARAMETER_BINDING,
                    objectKind,
                    objectId,
                    boundIds,
                    "Duplicate parameter bindings detected: " + duplicates));
        }
        if (!unknown.isEmpty()) {
            issues.add(new ParameterMappingIssue(
                    ParameterMappingIssue.IssueKind.UNKNOWN_PARAMETER_REFERENCE,
                    objectKind,
                    objectId,
                    boundIds,
                    "References unknown parameter IDs not present in model: " + unknown));
        }
    }
}
