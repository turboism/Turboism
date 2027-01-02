package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Builds structural {@link ReviewedHostContract} candidates for version-keyed hook targets.
 */
public final class ReviewedTargetContractSupport {

    private ReviewedTargetContractSupport() {}

    /**
     * Collects structural candidates for every reviewed release that {@code targetForVersion} supports.
     * @param targetForVersion the targetForVersion
     * @param targetClassesFor the targetClassesFor
     * @param requiredMethodsFor the requiredMethodsFor
     * @param contractKeyFor the contractKeyFor
     * @return the result
     * @param <T>> generic type parameter
     */
    public static <T> List<ReviewedHostContract.Candidate<Object>> candidates(
            final Function<String, Optional<T>> targetForVersion,
            final Function<T, Collection<String>> targetClassesFor,
            final Function<T, List<ReviewedHostContract.MethodSignatureSpec>> requiredMethodsFor,
            final Function<T, Object> contractKeyFor) {
        Objects.requireNonNull(targetForVersion, "targetForVersion");
        Objects.requireNonNull(targetClassesFor, "targetClassesFor");
        Objects.requireNonNull(requiredMethodsFor, "requiredMethodsFor");
        Objects.requireNonNull(contractKeyFor, "contractKeyFor");
        final List<ReviewedHostContract.Candidate<Object>> result = new ArrayList<>();
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Optional<T> target = targetForVersion.apply(version);
            if (target.isEmpty()) {
                continue;
            }
            final T bound = target.get();
            final List<String> classes = uniqueTargets(targetClassesFor.apply(bound));
            final List<ReviewedHostContract.MethodSignatureSpec> methods =
                    List.copyOf(Objects.requireNonNull(requiredMethodsFor.apply(bound), "requiredMethods"));
            final Object key = Objects.requireNonNull(contractKeyFor.apply(bound), "contractKey");
            result.add(new ReviewedHostContract.Candidate<>(version, key, classes, List.of(), methods));
        }
        return List.copyOf(result);
    }

    /**
     * Collects structural candidates whose target classes and method signatures stay constant across
     * supported versions.
     * @param targetForVersion the targetForVersion
     * @param targetClasses the targetClasses
     * @param requiredMethods the requiredMethods
     * @param contractKey the contractKey
     * @return the result
     * @param <T>> generic type parameter
     */
    public static <T> List<ReviewedHostContract.Candidate<Object>> candidates(
            final Function<String, Optional<T>> targetForVersion,
            final List<String> targetClasses,
            final List<ReviewedHostContract.MethodSignatureSpec> requiredMethods,
            final Object contractKey) {
        return candidates(
                targetForVersion, ignored -> targetClasses, ignored -> requiredMethods, ignored -> contractKey);
    }

    /**
     * Checks whether {@code artifact} resolves to one reviewed candidate contract.
     *
     * @param artifact the artifact
     * @param candidates the candidates
     * @return the result
     */
    public static boolean resolved(final Path artifact, final List<ReviewedHostContract.Candidate<Object>> candidates) {
        return artifact != null && ReviewedHostContract.resolved(artifact, candidates);
    }

    /**
     * Resolves {@code context} structurally and binds the target for the matched reviewed version.
     *
     * @param context the context
     * @param candidates the candidates
     * @param targetForVersion the targetForVersion
     * @return the result
     * @param <T>> generic type parameter
     */
    public static <T> Optional<T> resolveTarget(
            final InstallContext context,
            final List<ReviewedHostContract.Candidate<Object>> candidates,
            final Function<String, Optional<T>> targetForVersion) {
        final Path artifact = context.artifact();
        if (ReviewedHostContract.resolve(artifact, candidates) instanceof ReviewedHostContract.Bound<?> bound) {
            return targetForVersion.apply(bound.sourceVersion());
        }
        return Optional.empty();
    }

    private static List<String> uniqueTargets(final Collection<String> raw) {
        final Set<String> unique = new LinkedHashSet<>(Objects.requireNonNull(raw, "targetClasses"));
        return List.copyOf(unique);
    }
}
