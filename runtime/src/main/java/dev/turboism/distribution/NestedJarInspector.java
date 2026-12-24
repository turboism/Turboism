package dev.turboism.distribution;

import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class NestedJarInspector {
    private static final Limits DEFAULT_LIMITS = new Limits(32L * 1024 * 1024, 64L * 1024 * 1024, 256, 200.0);
    private final Limits limits;

    NestedJarInspector() {
        this(DEFAULT_LIMITS);
    }

    NestedJarInspector(Limits limits) {
        this.limits = java.util.Objects.requireNonNull(limits, "limits");
    }

    void inspect(String role, byte[] bytes, String path) throws DistributionValidationException {
        StrictZipArchive.Limits strictLimits = new StrictZipArchive.Limits(
                Math.max(ArchivePolicy.ENTRY_MAX, bytes.length),
                limits.entryMax(),
                limits.totalMax(),
                limits.countMax(),
                limits.ratioMax());
        ArchivePathPolicy policy = pathPolicy(path);
        boolean required = false;
        try (StrictZipArchive archive = StrictZipArchive.open(bytes, strictLimits, policy)) {
            for (StrictZipArchive.Entry entry : archive.entries()) {
                archive.consume(entry, null);
                required |= requiredClass(role, entry.name());
                contamination(role, entry.name(), path);
            }
        } catch (DistributionValidationException exception) {
            throw exception;
        } catch (ArchiveStructureException exception) {
            throw translate(exception, path);
        } catch (Exception exception) {
            fail(DistributionErrors.JAR_INVALID, "Artifact is not a valid JAR", path);
        }
        if (!required) {
            fail("ARTIFACT_REQUIRED_CLASS_MISSING", "Artifact lacks required framework classes", path);
        }
    }

    private static ArchivePathPolicy pathPolicy(String path) {
        return new ArchivePathPolicy() {
            @Override
            public void validateEntry(String name, boolean directory) throws ArchiveStructureException {
                try {
                    ArchivePolicy.safeRelative(name, "NESTED_PATH_UNSAFE", path);
                } catch (DistributionValidationException exception) {
                    throw new ArchiveStructureException(
                            exception.code(), exception.getMessage(), exception.problemPath());
                }
                if (name.toLowerCase(Locale.ROOT).startsWith("meta-inf/versions/")) {
                    throw new ArchiveStructureException(
                            "MULTI_RELEASE_JAR_UNSUPPORTED", "Multi-release JAR content is forbidden", path);
                }
            }

            @Override
            public void validateCollisions(List<String> names) throws ArchiveStructureException {
                Set<String> folded = new HashSet<>();
                for (String name : names) {
                    if (!folded.add(name.toLowerCase(Locale.ROOT))) {
                        throw new ArchiveStructureException("NESTED_PATH_COLLISION", "Nested path collision", path);
                    }
                }
            }

            @Override
            public boolean permitsDefaultDirectoryMetadata() {
                return true;
            }
        };
    }

    private static DistributionValidationException translate(ArchiveStructureException exception, String path) {
        return switch (exception.code()) {
            case "NESTED_PATH_UNSAFE", "NESTED_PATH_COLLISION", "MULTI_RELEASE_JAR_UNSUPPORTED" ->
                ArchivePolicy.problem(exception.code(), exception.getMessage(), path);
            case "ARCHIVE_ENTRY_TOO_LARGE" ->
                ArchivePolicy.problem("NESTED_ENTRY_TOO_LARGE", "Nested entry exceeds limit", path);
            case "ARCHIVE_TOTAL_TOO_LARGE" ->
                ArchivePolicy.problem("NESTED_TOTAL_TOO_LARGE", "Nested expanded total exceeds limit", path);
            case "ARCHIVE_ENTRY_LIMIT" -> ArchivePolicy.problem("NESTED_ENTRY_LIMIT", "Too many nested entries", path);
            case "ARCHIVE_COMPRESSION_RATIO" ->
                ArchivePolicy.problem("NESTED_COMPRESSION_RATIO", "Nested compression ratio exceeds limit", path);
            case "ARCHIVE_PATH_COLLISION" ->
                ArchivePolicy.problem("NESTED_PATH_COLLISION", "Nested path collision", path);
            default -> ArchivePolicy.problem(DistributionErrors.JAR_INVALID, "Artifact is not a valid JAR", path);
        };
    }

    private static boolean requiredClass(String role, String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".class")) return false;
        return role.equals("runtime")
                ? lower.startsWith("dev/turboism/") && !lower.startsWith("dev/turboism/sdk/")
                : lower.startsWith("dev/turboism/sdk/");
    }

    private static void contamination(String role, String name, String path) throws DistributionValidationException {
        if (forbidden(role, name)) {
            fail("FRAMEWORK_CONTENT_CONTAMINATION", "Forbidden framework artifact content: " + name, path);
        }
    }

    private static boolean forbidden(String role, String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (binary(lower)) return true;
        String file = lower.substring(lower.lastIndexOf('/') + 1);
        boolean test = file.matches(".*(?:test|tests|testcase)(?:\\$.*)?\\.class");
        if (lower.equals("meta-inf/turboism/plugin.json")
                || lower.contains("/test/")
                || test
                || lower.contains("live2d")
                || lower.contains("cubism")) return true;
        if (lower.startsWith("dev/turboism/plugin/")) return true;
        if (role.equals("runtime")) return lower.startsWith("dev/turboism/sdk/");
        return lower.startsWith("dev/turboism/core/")
                || lower.startsWith("dev/turboism/adapter/")
                || lower.startsWith("dev/turboism/hook/")
                || lower.startsWith("dev/turboism/mapping/");
    }

    private static boolean binary(String name) {
        return name.endsWith(".jar") || name.endsWith(".dll") || name.endsWith(".so") || name.endsWith(".dylib");
    }

    private static void fail(String code, String message, String path) throws DistributionValidationException {
        throw ArchivePolicy.problem(code, message, path);
    }

    record Limits(long entryMax, long totalMax, int countMax, double ratioMax) {
        Limits {
            if (entryMax < 0 || totalMax < 0 || countMax < 0 || ratioMax <= 0) {
                throw new IllegalArgumentException("Invalid nested JAR limits");
            }
        }
    }
}
