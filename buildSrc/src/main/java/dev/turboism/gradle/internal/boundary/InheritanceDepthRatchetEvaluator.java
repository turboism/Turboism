package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Deterministic implementation inheritance-depth ratchet evaluator for source trees such as
 * {@code runtime/src/main/java/dev/turboism/adapter/cubism/editor}.
 *
 * <p>Scans top-level class declarations synchronously, resolves local {@code extends} chains
 * within the configured directory tree, allows explicitly whitelisted polymorphic domain roots, and
 * rejects any new multi-layer implementation inheritance while enforcing strictly non-increasing
 * legacy allowlist entries.
 */
public final class InheritanceDepthRatchetEvaluator {

    private static final Pattern PACKAGE_DECLARATION =
            Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern EXPLICIT_IMPORT =
            Pattern.compile("^\\s*import\\s+(?!static\\b)([\\w.]+)\\.([A-Za-z_$][\\w$]*)\\s*;", Pattern.MULTILINE);
    private static final Pattern WILDCARD_IMPORT =
            Pattern.compile("^\\s*import\\s+(?!static\\b)([\\w.]+)\\.\\*\\s*;", Pattern.MULTILINE);

    private InheritanceDepthRatchetEvaluator() {}

    /**
     * Evaluates a list of inheritance-depth ratchets against the repository at {@code rootDir}.
     *
     * @param rootDir repository root directory
     * @param specs configured inheritance-depth ratchet specifications
     * @param enforceExact whether to require tightening or removal of stale legacy entries and
     *     whitelisted roots
     * @return deterministic list of violation messages (empty when passing)
     */
    public static List<String> evaluateAll(
            final Path rootDir, final List<InheritanceDepthRatchet> specs, final boolean enforceExact) {
        Objects.requireNonNull(rootDir, "rootDir");
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        final List<String> violations = new ArrayList<>();
        for (final InheritanceDepthRatchet spec : specs) {
            violations.addAll(evaluate(rootDir, spec, enforceExact));
        }
        return violations;
    }

    /**
     * Evaluates a single inheritance-depth ratchet against the repository at {@code rootDir}.
     *
     * @param rootDir repository root directory
     * @param spec configured inheritance-depth ratchet specification
     * @param enforceExact whether to require tightening or removal of stale legacy entries and
     *     whitelisted roots
     * @return deterministic list of violation messages (empty when passing)
     */
    public static List<String> evaluate(
            final Path rootDir, final InheritanceDepthRatchet spec, final boolean enforceExact) {
        Objects.requireNonNull(rootDir, "rootDir");
        Objects.requireNonNull(spec, "spec");
        final Path baseDir = rootDir.resolve(spec.directory());
        if (!Files.isDirectory(baseDir)) {
            return List.of();
        }

        final List<Path> javaFiles = collectJavaFiles(baseDir);
        final Map<String, ParsedClass> parsedByFqcn = new TreeMap<>();
        for (final Path file : javaFiles) {
            final String fileName = file.getFileName().toString();
            if ("package-info.java".equals(fileName) || "module-info.java".equals(fileName)) {
                continue;
            }
            final String simpleName = fileName.substring(0, fileName.length() - ".java".length());
            final ParsedClass parsed = parseFile(file, simpleName);
            if (parsed != null) {
                parsedByFqcn.put(parsed.fqcn(), parsed);
            }
        }

        final Set<String> localClasses = parsedByFqcn.keySet();
        final Map<String, String> localSuperByClass = new HashMap<>();
        for (final ParsedClass parsed : parsedByFqcn.values()) {
            localSuperByClass.put(parsed.fqcn(), resolveLocalSuper(parsed, localClasses));
        }

        final Map<String, List<String>> chainByClass = new TreeMap<>();
        final Set<String> whitelistedClasses = new HashSet<>();
        for (final String fqcn : localClasses) {
            final List<String> chain = computeChain(fqcn, localSuperByClass);
            chainByClass.put(fqcn, chain);
            for (final String member : chain) {
                if (spec.allowedPolymorphicRoots().contains(member)) {
                    whitelistedClasses.add(fqcn);
                    break;
                }
            }
        }

        final Set<String> coveredLegacyAncestors = new HashSet<>();
        for (final String leaf : spec.legacyMaxDepthByLeaf().keySet()) {
            final List<String> chain = chainByClass.get(leaf);
            if (chain != null && chain.size() > 1) {
                for (int i = 1; i < chain.size(); i++) {
                    coveredLegacyAncestors.add(chain.get(i));
                }
            }
        }

        final List<String> violations = new ArrayList<>();

        if (enforceExact) {
            for (final String allowedRoot : new TreeSet<>(spec.allowedPolymorphicRoots())) {
                if (!localClasses.contains(allowedRoot)) {
                    violations.add(spec.label()
                            + " allowedPolymorphicRoots entry is stale: "
                            + allowedRoot
                            + " does not exist under "
                            + spec.directory()
                            + "; remove it from gradle/boundaries/ratchets.json");
                }
            }
        }

        for (final Map.Entry<String, Integer> entry : new TreeMap<>(spec.legacyMaxDepthByLeaf()).entrySet()) {
            final String leaf = entry.getKey();
            final int legacyLimit = entry.getValue();
            if (legacyLimit <= spec.maxDepth()) {
                violations.add(spec.label()
                        + " legacy allowlist entry is invalid: "
                        + leaf
                        + " has legacy depth limit "
                        + legacyLimit
                        + " (<= maxDepth "
                        + spec.maxDepth()
                        + "); remove it from legacyMaxDepthByLeaf in gradle/boundaries/ratchets.json");
                continue;
            }
            final List<String> chain = chainByClass.get(leaf);
            if (chain == null) {
                if (enforceExact) {
                    violations.add(spec.label()
                            + " legacy allowlist entry is stale: "
                            + leaf
                            + " no longer exists under "
                            + spec.directory()
                            + "; remove it from legacyMaxDepthByLeaf in gradle/boundaries/ratchets.json");
                }
                continue;
            }
            if (whitelistedClasses.contains(leaf)) {
                if (enforceExact) {
                    violations.add(spec.label()
                            + " legacy allowlist entry is stale: "
                            + leaf
                            + " is covered by allowedPolymorphicRoots; remove it from legacyMaxDepthByLeaf in"
                            + " gradle/boundaries/ratchets.json");
                }
                continue;
            }
            final int actualDepth = chain.size();
            if (actualDepth > legacyLimit) {
                violations.add(spec.label()
                        + " ratchet exceeded: "
                        + leaf
                        + " has implementation inheritance depth "
                        + actualDepth
                        + " (legacy limit: "
                        + legacyLimit
                        + ", chain: "
                        + String.join(" -> ", chain)
                        + "); "
                        + spec.guidance());
            } else if (enforceExact && actualDepth <= spec.maxDepth()) {
                violations.add(spec.label()
                        + " legacy allowlist entry is stale: "
                        + leaf
                        + " now has implementation inheritance depth "
                        + actualDepth
                        + " (<= maxDepth "
                        + spec.maxDepth()
                        + "); remove it from legacyMaxDepthByLeaf in gradle/boundaries/ratchets.json");
            } else if (enforceExact && actualDepth < legacyLimit) {
                violations.add(spec.label()
                        + " legacy allowlist entry can be tightened: "
                        + leaf
                        + " now has implementation inheritance depth "
                        + actualDepth
                        + " (< legacy limit "
                        + legacyLimit
                        + "); tighten legacyMaxDepthByLeaf in gradle/boundaries/ratchets.json to "
                        + actualDepth);
            }
        }

        for (final Map.Entry<String, List<String>> entry : chainByClass.entrySet()) {
            final String fqcn = entry.getKey();
            if (whitelistedClasses.contains(fqcn)
                    || spec.legacyMaxDepthByLeaf().containsKey(fqcn)
                    || coveredLegacyAncestors.contains(fqcn)) {
                continue;
            }
            final List<String> chain = entry.getValue();
            final int actualDepth = chain.size();
            if (actualDepth > spec.maxDepth()) {
                violations.add(spec.label()
                        + " ratchet exceeded: "
                        + fqcn
                        + " has implementation inheritance depth "
                        + actualDepth
                        + " (limit: "
                        + spec.maxDepth()
                        + ", chain: "
                        + String.join(" -> ", chain)
                        + "); "
                        + spec.guidance());
            }
        }

        return violations;
    }

    private static List<String> computeChain(final String start, final Map<String, String> localSuperByClass) {
        final List<String> chain = new ArrayList<>();
        final Set<String> visited = new HashSet<>();
        String current = start;
        while (current != null && visited.add(current)) {
            chain.add(current);
            current = localSuperByClass.get(current);
        }
        return List.copyOf(chain);
    }

    private static String resolveLocalSuper(final ParsedClass parsed, final Set<String> localClasses) {
        final String raw = parsed.rawSuperClass();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (raw.contains(".") && localClasses.contains(raw)) {
            return raw;
        }
        final String imported = parsed.explicitImports().get(raw);
        if (imported != null && localClasses.contains(imported)) {
            return imported;
        }
        if (!parsed.packageName().isEmpty()) {
            final String samePackage = parsed.packageName() + "." + raw;
            if (localClasses.contains(samePackage)) {
                return samePackage;
            }
        } else if (localClasses.contains(raw)) {
            return raw;
        }
        for (final String wildcardPkg : parsed.wildcardImports()) {
            final String candidate = wildcardPkg + "." + raw;
            if (localClasses.contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static ParsedClass parseFile(final Path file, final String expectedSimpleName) {
        final String raw;
        try {
            raw = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read " + file, failure);
        }
        final String stripped = JavaSourceScan.stripCommentsAndStrings(raw);
        final Matcher pkgMatcher = PACKAGE_DECLARATION.matcher(stripped);
        final String packageName = pkgMatcher.find() ? pkgMatcher.group(1) : "";

        final Map<String, String> explicitImports = new HashMap<>();
        final Matcher importMatcher = EXPLICIT_IMPORT.matcher(stripped);
        while (importMatcher.find()) {
            explicitImports.put(importMatcher.group(2), importMatcher.group(1) + "." + importMatcher.group(2));
        }

        final List<String> wildcardImports = new ArrayList<>();
        final Matcher wildcardMatcher = WILDCARD_IMPORT.matcher(stripped);
        while (wildcardMatcher.find()) {
            wildcardImports.add(wildcardMatcher.group(1));
        }

        final TopLevelClassDeclaration decl = parseTopLevelClass(stripped, expectedSimpleName);
        if (decl == null) {
            return null;
        }
        final String fqcn = packageName.isEmpty() ? expectedSimpleName : packageName + "." + expectedSimpleName;
        return new ParsedClass(fqcn, packageName, decl.rawSuperClass(), explicitImports, wildcardImports);
    }

    private static TopLevelClassDeclaration parseTopLevelClass(final String stripped, final String expectedSimpleName) {
        final int length = stripped.length();
        int braceDepth = 0;
        int index = 0;
        while (index < length) {
            final char c = stripped.charAt(index);
            if (c == '{') {
                braceDepth++;
                index++;
                continue;
            }
            if (c == '}') {
                braceDepth = Math.max(0, braceDepth - 1);
                index++;
                continue;
            }
            if (braceDepth == 0 && Character.isJavaIdentifierStart(c)) {
                final int start = index;
                while (index < length && Character.isJavaIdentifierPart(stripped.charAt(index))) {
                    index++;
                }
                final String token = stripped.substring(start, index);
                if ("class".equals(token)) {
                    int cursor = skipWhitespace(stripped, index);
                    final int nameStart = cursor;
                    while (cursor < length && Character.isJavaIdentifierPart(stripped.charAt(cursor))) {
                        cursor++;
                    }
                    final String className = stripped.substring(nameStart, cursor);
                    if (expectedSimpleName.equals(className)) {
                        cursor = skipWhitespace(stripped, cursor);
                        if (cursor < length && stripped.charAt(cursor) == '<') {
                            cursor = skipAngleBrackets(stripped, cursor);
                            cursor = skipWhitespace(stripped, cursor);
                        }
                        final String nextWord = readIdentifier(stripped, cursor);
                        if ("extends".equals(nextWord)) {
                            cursor = skipWhitespace(stripped, cursor + nextWord.length());
                            final String superType = readQualifiedName(stripped, cursor);
                            return new TopLevelClassDeclaration(superType.isEmpty() ? null : superType);
                        }
                        return new TopLevelClassDeclaration(null);
                    }
                }
                continue;
            }
            index++;
        }
        return null;
    }

    private static int skipWhitespace(final String text, int index) {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private static int skipAngleBrackets(final String text, int index) {
        int depth = 0;
        while (index < text.length()) {
            final char c = text.charAt(index++);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return index;
    }

    private static String readIdentifier(final String text, final int start) {
        if (start >= text.length() || !Character.isJavaIdentifierStart(text.charAt(start))) {
            return "";
        }
        int end = start + 1;
        while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
            end++;
        }
        return text.substring(start, end);
    }

    private static String readQualifiedName(final String text, int index) {
        final StringBuilder sb = new StringBuilder();
        while (index < text.length()) {
            final String segment = readIdentifier(text, index);
            if (segment.isEmpty()) {
                break;
            }
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(segment);
            index = skipWhitespace(text, index + segment.length());
            if (index < text.length() && text.charAt(index) == '.') {
                index = skipWhitespace(text, index + 1);
            } else {
                break;
            }
        }
        return sb.toString();
    }

    private static List<Path> collectJavaFiles(final Path baseDir) {
        try (Stream<Path> stream = Files.walk(baseDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(
                            path -> baseDir.relativize(path).toString().replace('\\', '/')))
                    .toList();
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to walk " + baseDir, failure);
        }
    }

    private record TopLevelClassDeclaration(String rawSuperClass) {}

    private record ParsedClass(
            String fqcn,
            String packageName,
            String rawSuperClass,
            Map<String, String> explicitImports,
            List<String> wildcardImports) {}

    /**
     * Declarative implementation inheritance-depth ratchet for one source directory tree.
     *
     * @param id unique identifier for the ratchet entry
     * @param label human-readable prefix used in violation messages
     * @param directory repository-relative directory path scanned recursively
     * @param maxDepth maximum allowed local implementation inheritance depth (1 means no local superclass)
     * @param allowedPolymorphicRoots fully qualified class names of legitimate domain polymorphic roots
     * @param legacyMaxDepthByLeaf strictly non-increasing transitional depth allowlist keyed by leaf FQCN
     * @param guidance remediation guidance appended to ratchet violations
     */
    public record InheritanceDepthRatchet(
            String id,
            String label,
            String directory,
            int maxDepth,
            Set<String> allowedPolymorphicRoots,
            Map<String, Integer> legacyMaxDepthByLeaf,
            String guidance) {

        /**
         * Compact constructor normalizing collection fields to unmodifiable copies.
         *
         * @param id unique identifier for the ratchet entry
         * @param label human-readable prefix used in violation messages
         * @param directory repository-relative directory path scanned recursively
         * @param maxDepth maximum allowed local implementation inheritance depth
         * @param allowedPolymorphicRoots fully qualified class names of legitimate domain polymorphic roots
         * @param legacyMaxDepthByLeaf strictly non-increasing transitional depth allowlist keyed by leaf FQCN
         * @param guidance remediation guidance appended to ratchet violations
         */
        public InheritanceDepthRatchet {
            allowedPolymorphicRoots = allowedPolymorphicRoots == null ? Set.of() : Set.copyOf(allowedPolymorphicRoots);
            legacyMaxDepthByLeaf = legacyMaxDepthByLeaf == null
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(legacyMaxDepthByLeaf));
        }
    }
}
