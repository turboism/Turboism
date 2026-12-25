package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Static source-scanning ratchet gate covering every ASM {@code ClassVisitor}/{@code MethodVisitor}
 * implementation under {@code runtime/src/main/java/dev/turboism/adapter/cubism/}.
 *
 * <p>Recognizes both direct {@link BytecodeContractTable} references and indirect bindings through
 * {@code ReviewedMethodShape} or {@code CONTRACT_ID} (including package-level transformer
 * coordinators that delegate bytecode rewriting to sibling patchers). Every uncovered ASM visitor
 * must be explicitly listed in
 * {@code scripts/verification-sources/bytecode-contract-coverage-baseline.json}; neither new
 * uncovered visitors nor stale already-covered baseline entries are allowed.</p>
 */
final class AsmVisitorContractCoverageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ASM_VISITOR_PATTERN = Pattern.compile(
            "\\b(?:extends|new)\\s+(?:ClassVisitor|MethodVisitor|AdviceAdapter|GeneratorAdapter|LocalVariablesSorter)\\b");
    private static final Pattern CONTRACT_BINDING_PATTERN = Pattern.compile("\\bBytecodeContractTable\\b"
            + "|\\bBytecodeContract\\b"
            + "|\\bReviewedMethodShape\\.(?:resolveExpected|readObserved|matches|methodShapeSpecs)\\b"
            + "|\\bCONTRACT_ID\\b");

    @TempDir
    Path tempDir;

    record ScanReport(int totalVisitors, Set<String> coveredVisitors, Set<String> uncoveredVisitors) {}

    record RatchetCheck(List<String> newUncovered, List<String> staleBaseline) {
        boolean isSuccess() {
            return newUncovered.isEmpty() && staleBaseline.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("ASM visitor bytecode-contract coverage ratchet failed:");
            if (!newUncovered.isEmpty()) {
                sb.append("\n  New ASM visitor(s) missing verified bytecode contract coverage (")
                        .append(newUncovered.size())
                        .append("):");
                for (final String path : newUncovered) {
                    sb.append("\n    + ").append(path);
                }
            }
            if (!staleBaseline.isEmpty()) {
                sb.append("\n  Stale baseline entry/entries now covered or removed (")
                        .append(staleBaseline.size())
                        .append("):");
                for (final String path : staleBaseline) {
                    sb.append("\n    - ").append(path);
                }
            }
            return sb.toString();
        }
    }

    @Test
    void everyAsmVisitorUnderAdapterCubismHasContractOrMatchesRatchetBaseline() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path adapterCubismRoot = projectRoot.resolve("runtime/src/main/java/dev/turboism/adapter/cubism");
        final Path baselinePath =
                projectRoot.resolve("scripts/verification-sources/bytecode-contract-coverage-baseline.json");
        assertTrue(Files.isDirectory(adapterCubismRoot), "Missing adapter/cubism source root: " + adapterCubismRoot);
        assertTrue(Files.isRegularFile(baselinePath), "Missing coverage baseline manifest: " + baselinePath);

        final ScanReport report = scanDirectory(adapterCubismRoot);
        assertTrue(
                report.totalVisitors() >= 161,
                "Expected at least 161 ASM visitors under adapter/cubism, found " + report.totalVisitors());

        final Set<String> baselineUncovered = loadUncoveredBaseline(baselinePath);
        final RatchetCheck check = checkRatchet(report.uncoveredVisitors(), baselineUncovered);
        assertTrue(check.isSuccess(), check.formatFailureSummary());
    }

    @Test
    void rejectsNewUncoveredVisitorAndAcceptsDirectReviewedMethodShapeAndCoordinatorCoverage() throws Exception {
        final Path srcRoot = tempDir.resolve("cubism");
        Files.createDirectories(srcRoot.resolve("direct"));
        Files.createDirectories(srcRoot.resolve("indirect"));
        Files.createDirectories(srcRoot.resolve("missing"));

        Files.writeString(srcRoot.resolve("direct/DirectTransformer.java"), """
                package dev.turboism.adapter.cubism.direct;
                import dev.turboism.mapping.verification.BytecodeContractTable;
                import org.objectweb.asm.ClassVisitor;
                class DirectTransformer extends ClassVisitor {
                    DirectTransformer() {
                        super(0);
                        BytecodeContractTable.load("sample");
                    }
                }
                """);
        Files.writeString(srcRoot.resolve("indirect/CoordinatorTransformer.java"), """
                package dev.turboism.adapter.cubism.indirect;
                class CoordinatorTransformer {
                    private static final String CONTRACT_ID = "sample-indirect";
                    void check() {
                        ReviewedMethodShape.resolveExpected(CONTRACT_ID, "default", null, "a", "b", "()V");
                    }
                }
                """);
        Files.writeString(srcRoot.resolve("indirect/SiblingPatcher.java"), """
                package dev.turboism.adapter.cubism.indirect;
                import org.objectweb.asm.MethodVisitor;
                class SiblingPatcher extends MethodVisitor {
                    SiblingPatcher() { super(0); }
                }
                """);
        Files.writeString(srcRoot.resolve("missing/UnregisteredVisitor.java"), """
                package dev.turboism.adapter.cubism.missing;
                import org.objectweb.asm.ClassVisitor;
                class UnregisteredVisitor extends ClassVisitor {
                    UnregisteredVisitor() { super(0); }
                }
                """);

        final ScanReport report = scanDirectory(srcRoot);
        assertEquals(3, report.totalVisitors());
        assertEquals(Set.of("direct/DirectTransformer.java", "indirect/SiblingPatcher.java"), report.coveredVisitors());
        assertEquals(Set.of("missing/UnregisteredVisitor.java"), report.uncoveredVisitors());

        final RatchetCheck failNew = checkRatchet(report.uncoveredVisitors(), Set.of());
        assertFalse(failNew.isSuccess());
        assertEquals(List.of("missing/UnregisteredVisitor.java"), failNew.newUncovered());

        final RatchetCheck failStale = checkRatchet(
                report.uncoveredVisitors(),
                Set.of("missing/UnregisteredVisitor.java", "stale/AlreadyFixedVisitor.java"));
        assertFalse(failStale.isSuccess());
        assertEquals(List.of("stale/AlreadyFixedVisitor.java"), failStale.staleBaseline());

        final RatchetCheck passExact =
                checkRatchet(report.uncoveredVisitors(), Set.of("missing/UnregisteredVisitor.java"));
        assertTrue(passExact.isSuccess(), passExact.formatFailureSummary());
    }

    static ScanReport scanDirectory(final Path root) throws IOException {
        final List<Path> javaFiles;
        try (Stream<Path> stream = Files.walk(root)) {
            javaFiles = stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
        final Set<String> coveredPackages = new HashSet<>();
        final List<Path> visitorFiles = new ArrayList<>();
        for (final Path file : javaFiles) {
            final String content = Files.readString(file, StandardCharsets.UTF_8);
            final String pkg = relativePackage(root, file);
            if (CONTRACT_BINDING_PATTERN.matcher(content).find()) {
                coveredPackages.add(pkg);
            }
            if (ASM_VISITOR_PATTERN.matcher(content).find()) {
                visitorFiles.add(file);
            }
        }
        final Set<String> covered = new TreeSet<>();
        final Set<String> uncovered = new TreeSet<>();
        for (final Path file : visitorFiles) {
            final String rel = root.relativize(file).toString().replace('\\', '/');
            final String pkg = relativePackage(root, file);
            if (coveredPackages.contains(pkg)) {
                covered.add(rel);
            } else {
                uncovered.add(rel);
            }
        }
        return new ScanReport(
                visitorFiles.size(), Collections.unmodifiableSet(covered), Collections.unmodifiableSet(uncovered));
    }

    private static String relativePackage(final Path root, final Path file) {
        final Path parent = file.getParent();
        if (parent == null || parent.equals(root)) {
            return "";
        }
        return root.relativize(parent).toString().replace('\\', '/');
    }

    static Set<String> loadUncoveredBaseline(final Path baselinePath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
        final JsonNode array = root.path("uncoveredAsmVisitors");
        final Set<String> entries = new TreeSet<>();
        if (array.isArray()) {
            for (final JsonNode item : array) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    entries.add(item.asText());
                }
            }
        }
        return Collections.unmodifiableSet(entries);
    }

    static RatchetCheck checkRatchet(final Set<String> observedUncovered, final Set<String> baselineUncovered) {
        final List<String> newUncovered = new ArrayList<>();
        final List<String> staleBaseline = new ArrayList<>();
        for (final String path : observedUncovered) {
            if (!baselineUncovered.contains(path)) {
                newUncovered.add(path);
            }
        }
        for (final String path : baselineUncovered) {
            if (!observedUncovered.contains(path)) {
                staleBaseline.add(path);
            }
        }
        return new RatchetCheck(List.copyOf(newUncovered), List.copyOf(staleBaseline));
    }
}
