package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Deterministic architectural convergence ratchet for the runtime permission subsystem.
 *
 * <p>Caps both the legacy {@code PermissionChecked*.java} decorator footprint (file count and
 * per-file line ceiling) and the number of non-{@code NONE} branches in
 * {@code GatewayPermissionPrimitives.ExplicitDomain}, preventing hand-written permission
 * duplication from regrowing outside the declarative JSON permission policy contract.</p>
 */
public final class PermissionConvergenceRatchetEvaluator {

    private static final Pattern EXPLICIT_DOMAIN_ENUM =
            Pattern.compile("enum\\s+ExplicitDomain\\s*\\{([^}]*)\\}", Pattern.DOTALL);
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\r\\n]*");
    private static final Pattern ENUM_CONSTANT_NAME = Pattern.compile("^([A-Z][A-Z0-9_]*)\\b");

    private PermissionConvergenceRatchetEvaluator() {}

    /**
     * Evaluates the permission convergence ratchet against the repository at {@code rootDir}.
     *
     * @param rootDir repository root directory
     * @param spec permission convergence ratchet specification
     * @param enforceExact whether to require tightening when counts fall below configured ceilings
     * @return deterministic list of violation messages (empty when passing)
     */
    public static List<String> evaluate(
            final Path rootDir, final PermissionConvergenceRatchet spec, final boolean enforceExact) {
        Objects.requireNonNull(rootDir, "rootDir");
        if (spec == null) {
            return List.of();
        }
        final List<String> violations = new ArrayList<>();
        evaluatePermissionCheckedFiles(rootDir, spec, enforceExact, violations);
        evaluateExplicitDomainBranches(rootDir, spec, enforceExact, violations);
        return violations;
    }

    private static void evaluatePermissionCheckedFiles(
            final Path rootDir,
            final PermissionConvergenceRatchet spec,
            final boolean enforceExact,
            final List<String> violations) {
        final Path scanRoot = rootDir.resolve(spec.permissionCheckedRoot());
        if (!Files.isDirectory(scanRoot)) {
            violations.add("Permission convergence ratchet root does not exist: " + spec.permissionCheckedRoot());
            return;
        }
        final List<Path> matched;
        try (Stream<Path> stream = Files.walk(scanRoot)) {
            matched = stream.filter(Files::isRegularFile)
                    .filter(path -> {
                        final String name = path.getFileName().toString();
                        return name.startsWith("PermissionChecked") && name.endsWith(".java");
                    })
                    .sorted(Comparator.comparing(
                            path -> rootDir.relativize(path).toString().replace('\\', '/')))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to scan " + scanRoot, e);
        }

        final int fileCount = matched.size();
        if (fileCount > spec.maxPermissionCheckedFiles()) {
            violations.add("Permission convergence ratchet exceeded: found "
                    + fileCount
                    + " PermissionChecked*.java files under "
                    + spec.permissionCheckedRoot()
                    + " (limit: "
                    + spec.maxPermissionCheckedFiles()
                    + "); declare new service permissions in sdk-permission-policy.json / ServiceGateInstaller"
                    + " instead of adding hand-written PermissionChecked decorators");
        } else if (enforceExact && fileCount < spec.maxPermissionCheckedFiles()) {
            violations.add("Permission convergence ratchet can be tightened: found "
                    + fileCount
                    + " PermissionChecked*.java files under "
                    + spec.permissionCheckedRoot()
                    + " (< limit "
                    + spec.maxPermissionCheckedFiles()
                    + "); tighten permissionConvergence.maxPermissionCheckedFiles in gradle/boundaries/ratchets.json to "
                    + fileCount);
        }

        for (final Path file : matched) {
            final int lines = countLines(file);
            if (lines > spec.maxPermissionCheckedFileLines()) {
                final String rel = rootDir.relativize(file).toString().replace('\\', '/');
                violations.add("Permission convergence file-size ratchet exceeded: "
                        + rel
                        + " has "
                        + lines
                        + " lines (limit: "
                        + spec.maxPermissionCheckedFileLines()
                        + "); decompose or migrate permission rules to sdk-permission-policy.json");
            }
        }
    }

    private static void evaluateExplicitDomainBranches(
            final Path rootDir,
            final PermissionConvergenceRatchet spec,
            final boolean enforceExact,
            final List<String> violations) {
        final Path sourceFile = rootDir.resolve(spec.explicitDomainSourceFile());
        if (!Files.isRegularFile(sourceFile)) {
            violations.add("Permission convergence ratchet missing ExplicitDomain source file: "
                    + spec.explicitDomainSourceFile());
            return;
        }
        final String content;
        try {
            content = Files.readString(sourceFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read " + sourceFile, e);
        }
        final Matcher matcher = EXPLICIT_DOMAIN_ENUM.matcher(content);
        if (!matcher.find()) {
            violations.add("Permission convergence ratchet could not locate enum ExplicitDomain in "
                    + spec.explicitDomainSourceFile());
            return;
        }
        String body = matcher.group(1);
        body = BLOCK_COMMENT.matcher(body).replaceAll(" ");
        body = LINE_COMMENT.matcher(body).replaceAll(" ");
        final int semicolon = body.indexOf(';');
        if (semicolon >= 0) {
            body = body.substring(0, semicolon);
        }
        int nonNoneCount = 0;
        for (final String rawToken : body.split(",")) {
            final String token = rawToken.trim();
            if (token.isEmpty()) {
                continue;
            }
            final Matcher nameMatcher = ENUM_CONSTANT_NAME.matcher(token);
            if (nameMatcher.find()) {
                final String constant = nameMatcher.group(1);
                if (!"NONE".equals(constant)) {
                    nonNoneCount++;
                }
            }
        }
        if (nonNoneCount > spec.maxExplicitDomainBranches()) {
            violations.add(
                    "Permission convergence ExplicitDomain ratchet exceeded: "
                            + spec.explicitDomainSourceFile()
                            + " declares "
                            + nonNoneCount
                            + " non-NONE ExplicitDomain constants (limit: "
                            + spec.maxExplicitDomainBranches()
                            + "); declare gateway policies in sdk-permission-policy.json instead of adding ExplicitDomain branches");
        } else if (enforceExact && nonNoneCount < spec.maxExplicitDomainBranches()) {
            violations.add("Permission convergence ExplicitDomain ratchet can be tightened: "
                    + spec.explicitDomainSourceFile()
                    + " now declares "
                    + nonNoneCount
                    + " non-NONE ExplicitDomain constants (< limit "
                    + spec.maxExplicitDomainBranches()
                    + "); tighten permissionConvergence.maxExplicitDomainBranches in gradle/boundaries/ratchets.json to "
                    + nonNoneCount);
        }
    }

    private static int countLines(final Path file) {
        try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
            return (int) lines.count();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to count lines in " + file, e);
        }
    }

    /**
     * Declarative ratchet capping legacy hand-written permission wrappers and gateway explicit
     * domain branches.
     *
     * @param permissionCheckedRoot repository-relative root directory scanned for {@code PermissionChecked*.java}
     * @param maxPermissionCheckedFiles exact ceiling on {@code PermissionChecked*.java} file count
     * @param maxPermissionCheckedFileLines maximum line count permitted for any {@code PermissionChecked*.java} file
     * @param explicitDomainSourceFile repository-relative path containing {@code enum ExplicitDomain}
     * @param maxExplicitDomainBranches exact ceiling on non-{@code NONE} {@code ExplicitDomain} enum constants
     */
    public record PermissionConvergenceRatchet(
            String permissionCheckedRoot,
            int maxPermissionCheckedFiles,
            int maxPermissionCheckedFileLines,
            String explicitDomainSourceFile,
            int maxExplicitDomainBranches) {}
}
