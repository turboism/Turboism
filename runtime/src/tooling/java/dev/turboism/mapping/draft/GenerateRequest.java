package dev.turboism.mapping.draft;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Explicit, single-edge recipe for producing one class-runtime update candidate.
 *
 * @param artifact path to the host JAR artifact to scan
 * @param targetPack repository-relative path to the DRAFT mapping pack JSON
 * @param semanticName semantic entry name inside the target mapping pack
 * @param expectedOldRuntime expected current runtime class name before replacement
 * @param callerOwner internal binary class name of the caller site
 * @param callerName method name of the caller site
 * @param callerDescriptor JVM method descriptor of the caller site
 * @param targetMethodName invoked target method name
 * @param targetMethodDescriptor JVM descriptor of the invoked target method
 * @param invocationConstraint allowed invocation kind for matching call sites
 * @param outputDirectory optional output directory for generated bundle files, or {@code null} for the default
 * @param worktreeId worktree identifier isolating generated review artifacts
 */
public record GenerateRequest(
        Path artifact,
        String targetPack,
        String semanticName,
        String expectedOldRuntime,
        String callerOwner,
        String callerName,
        String callerDescriptor,
        String targetMethodName,
        String targetMethodDescriptor,
        InvocationConstraint invocationConstraint,
        Path outputDirectory,
        String worktreeId) {
    /**
     * Validates non-null recipe fields and defaults {@code worktreeId} to {@code mapping-review-local}.
     *
     * @param artifact path to the host JAR artifact to scan
     * @param targetPack repository-relative path to the DRAFT mapping pack JSON
     * @param semanticName semantic entry name inside the target mapping pack
     * @param expectedOldRuntime expected current runtime class name before replacement
     * @param callerOwner internal binary class name of the caller site
     * @param callerName method name of the caller site
     * @param callerDescriptor JVM method descriptor of the caller site
     * @param targetMethodName invoked target method name
     * @param targetMethodDescriptor JVM descriptor of the invoked target method
     * @param invocationConstraint allowed invocation kind for matching call sites
     * @param outputDirectory optional output directory for generated bundle files, or {@code null} for the default
     * @param worktreeId worktree identifier isolating generated review artifacts
     */
    public GenerateRequest {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(targetPack, "targetPack");
        Objects.requireNonNull(semanticName, "semanticName");
        Objects.requireNonNull(expectedOldRuntime, "expectedOldRuntime");
        Objects.requireNonNull(callerOwner, "callerOwner");
        Objects.requireNonNull(callerName, "callerName");
        Objects.requireNonNull(callerDescriptor, "callerDescriptor");
        Objects.requireNonNull(targetMethodName, "targetMethodName");
        Objects.requireNonNull(targetMethodDescriptor, "targetMethodDescriptor");
        Objects.requireNonNull(invocationConstraint, "invocationConstraint");
        if (worktreeId == null) worktreeId = "mapping-review-local";
    }

    /**
     * Creates a request using the default output location ({@code build/mapping-review}) and default worktree id.
     *
     * @param artifact path to the host JAR artifact to scan
     * @param targetPack repository-relative path to the DRAFT mapping pack JSON
     * @param semanticName semantic entry name inside the target mapping pack
     * @param expectedOldRuntime expected current runtime class name before replacement
     * @param callerOwner internal binary class name of the caller site
     * @param callerName method name of the caller site
     * @param callerDescriptor JVM method descriptor of the caller site
     * @param targetMethodName invoked target method name
     * @param targetMethodDescriptor JVM descriptor of the invoked target method
     * @param invocationConstraint allowed invocation kind for matching call sites
     */
    public GenerateRequest(
            final Path artifact,
            final String targetPack,
            final String semanticName,
            final String expectedOldRuntime,
            final String callerOwner,
            final String callerName,
            final String callerDescriptor,
            final String targetMethodName,
            final String targetMethodDescriptor,
            final InvocationConstraint invocationConstraint) {
        this(
                artifact,
                targetPack,
                semanticName,
                expectedOldRuntime,
                callerOwner,
                callerName,
                callerDescriptor,
                targetMethodName,
                targetMethodDescriptor,
                invocationConstraint,
                null,
                "mapping-review-local");
    }

    /**
     * Creates a request with an explicit output directory and the default worktree id.
     *
     * @param artifact path to the host JAR artifact to scan
     * @param targetPack repository-relative path to the DRAFT mapping pack JSON
     * @param semanticName semantic entry name inside the target mapping pack
     * @param expectedOldRuntime expected current runtime class name before replacement
     * @param callerOwner internal binary class name of the caller site
     * @param callerName method name of the caller site
     * @param callerDescriptor JVM method descriptor of the caller site
     * @param targetMethodName invoked target method name
     * @param targetMethodDescriptor JVM descriptor of the invoked target method
     * @param invocationConstraint allowed invocation kind for matching call sites
     * @param outputDirectory output directory for generated bundle files, or {@code null} for the default
     */
    public GenerateRequest(
            final Path artifact,
            final String targetPack,
            final String semanticName,
            final String expectedOldRuntime,
            final String callerOwner,
            final String callerName,
            final String callerDescriptor,
            final String targetMethodName,
            final String targetMethodDescriptor,
            final InvocationConstraint invocationConstraint,
            final Path outputDirectory) {
        this(
                artifact,
                targetPack,
                semanticName,
                expectedOldRuntime,
                callerOwner,
                callerName,
                callerDescriptor,
                targetMethodName,
                targetMethodDescriptor,
                invocationConstraint,
                outputDirectory,
                "mapping-review-local");
    }
}
