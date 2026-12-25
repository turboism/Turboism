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
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline static coverage ratchet ensuring every ASM {@code ClassVisitor}/{@code MethodVisitor}
 * implementation under {@code dev.turboism.adapter.cubism} is either bound to a verified bytecode
 * contract (directly via {@code BytecodeContract}/{@code CONTRACT_ID}/{@code ReviewedMethodShape}
 * or via a same-package contract binding) or explicitly tracked in the transition baseline.
 *
 * <p>Enforced in both directions:
 *
 * <ul>
 *   <li>Any new ASM visitor without a contract binding fails the test.
 *   <li>Any stale baseline entry that has since gained contract coverage fails the test so the
 *       baseline only shrinks over time.
 * </ul>
 */
final class AsmVisitorContractCoverageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path ADAPTER_CUBISM_ROOT = Paths.get("src/main/java/dev/turboism/adapter/cubism");
    private static final Path BASELINE_PATH =
            Paths.get("../scripts/verification-sources/bytecode-contract-coverage-baseline.json");

    private static final Pattern ASM_VISITOR_PATTERN =
            Pattern.compile("\\b(?:extends\\s+(?:ClassVisitor|MethodVisitor|AdviceAdapter|GeneratorAdapter)"
                    + "|new\\s+(?:ClassVisitor|MethodVisitor)\\s*\\()");

    private static final Pattern CONTRACT_BINDING_PATTERN =
            Pattern.compile("\\b(?:BytecodeContract(?:Table)?|CONTRACT_ID|ReviewedMethodShape\\s*\\."
                    + "\\s*(?:resolveExpected|readObserved|matches|methodShapeSpecs))\\b");

    @TempDir
    Path tempDir;

    @Test
    void everyAsmVisitorUnderAdapterCubismMatchesContractCoverageBaseline() throws Exception {
        assertTrue(Files.isDirectory(ADAPTER_CUBISM_ROOT), "Missing adapter source root: " + ADAPTER_CUBISM_ROOT);
        assertTrue(Files.isRegularFile(BASELINE_PATH), "Missing coverage baseline file: " + BASELINE_PATH);

        final ScanResult scan = scanAsmVisitors(ADAPTER_CUBISM_ROOT);
        assertTrue(scan.totalAsmVisitors() > 0, "Expected ASM visitors under " + ADAPTER_CUBISM_ROOT);

        final Set<String> baselineUncovered = readBaselineUncoveredVisitors(BASELINE_PATH);
        final RatchetResult ratchet = evaluateRatchet(scan.uncoveredVisitors(), baselineUncovered);
        assertTrue(ratchet.isSuccess(), ratchet.formatFailureSummary(scan));
    }

    @Test
    void failsWhenNewUncoveredAsmVisitorIsAdded() throws Exception {
        final Path pkg = Files.createDirectories(tempDir.resolve("sample"));
        Files.writeString(pkg.resolve("NewUncoveredTransformer.java"), """
                package dev.turboism.adapter.cubism.sample;
                import org.objectweb.asm.ClassVisitor;
                final class NewUncoveredTransformer {
                    ClassVisitor visitor() {
                        return new ClassVisitor(0) {};
                    }
                }
                """, StandardCharsets.UTF_8);

        final ScanResult scan = scanAsmVisitors(tempDir);
        assertEquals(1, scan.totalAsmVisitors());
        assertEquals(Set.of("sample/NewUncoveredTransformer.java"), scan.uncoveredVisitors());

        final RatchetResult ratchet = evaluateRatchet(scan.uncoveredVisitors(), Set.of());
        assertFalse(ratchet.isSuccess());
        assertEquals(List.of("sample/NewUncoveredTransformer.java"), ratchet.newUncovered());
        assertTrue(ratchet.staleBaseline().isEmpty());
    }

    @Test
    void failsWhenBaselineContainsStaleCoveredVisitorAndRecognizesDirectAndPackageBindings() throws Exception {
        final Path directPkg = Files.createDirectories(tempDir.resolve("direct"));
        Files.writeString(directPkg.resolve("DirectContractVisitor.java"), """
                package dev.turboism.adapter.cubism.direct;
                import org.objectweb.asm.MethodVisitor;
                final class DirectContractVisitor extends MethodVisitor {
                    private static final String CONTRACT_ID = "sample-contract";
                    DirectContractVisitor() { super(0); }
                }
                """, StandardCharsets.UTF_8);

        final Path shapePkg = Files.createDirectories(tempDir.resolve("shape"));
        Files.writeString(shapePkg.resolve("ShapeHelper.java"), """
                package dev.turboism.adapter.cubism.shape;
                final class ShapeHelper {
                    void check() {
                        ReviewedMethodShape.resolveExpected("x", "5.3.00");
                    }
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(shapePkg.resolve("SiblingAsmTransformer.java"), """
                package dev.turboism.adapter.cubism.shape;
                import org.objectweb.asm.ClassVisitor;
                final class SiblingAsmTransformer extends ClassVisitor {
                    SiblingAsmTransformer() { super(0); }
                }
                """, StandardCharsets.UTF_8);

        final ScanResult scan = scanAsmVisitors(tempDir);
        assertEquals(2, scan.totalAsmVisitors());
        assertTrue(scan.uncoveredVisitors().isEmpty(), "Expected both visitors covered: " + scan.uncoveredVisitors());

        final RatchetResult ratchet =
                evaluateRatchet(scan.uncoveredVisitors(), Set.of("direct/DirectContractVisitor.java"));
        assertFalse(ratchet.isSuccess());
        assertTrue(ratchet.newUncovered().isEmpty());
        assertEquals(List.of("direct/DirectContractVisitor.java"), ratchet.staleBaseline());
    }

    static ScanResult scanAsmVisitors(final Path root) throws IOException {
        final List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(root)) {
            javaFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        final Set<String> coveredPackages = new LinkedHashSet<>();
        final List<Path> asmVisitorFiles = new ArrayList<>();
        final Set<Path> directlyCoveredFiles = new LinkedHashSet<>();

        for (final Path file : javaFiles) {
            final String content = Files.readString(file, StandardCharsets.UTF_8);
            final boolean hasContractBinding =
                    CONTRACT_BINDING_PATTERN.matcher(content).find();
            if (hasContractBinding) {
                directlyCoveredFiles.add(file);
                coveredPackages.add(relativePackageKey(root, file));
            }
            if (ASM_VISITOR_PATTERN.matcher(content).find()) {
                asmVisitorFiles.add(file);
            }
        }

        final Set<String> uncovered = new TreeSet<>();
        int directlyCovered = 0;
        int packageCovered = 0;
        for (final Path visitorFile : asmVisitorFiles) {
            if (directlyCoveredFiles.contains(visitorFile)) {
                directlyCovered++;
            } else if (coveredPackages.contains(relativePackageKey(root, visitorFile))) {
                packageCovered++;
            } else {
                uncovered.add(root.relativize(visitorFile).toString().replace('\\', '/'));
            }
        }

        return new ScanResult(
                asmVisitorFiles.size(), directlyCovered, packageCovered, Collections.unmodifiableSet(uncovered));
    }

    private static String relativePackageKey(final Path root, final Path file) {
        final Path parent = file.getParent();
        if (parent == null || parent.equals(root)) {
            return "";
        }
        return root.relativize(parent).toString().replace('\\', '/');
    }

    private static Set<String> readBaselineUncoveredVisitors(final Path baselinePath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
        final JsonNode array = root.get("uncoveredAsmVisitors");
        if (array == null || !array.isArray()) {
            throw new IllegalStateException("Missing uncoveredAsmVisitors array in " + baselinePath);
        }
        final Set<String> out = new TreeSet<>();
        for (final JsonNode item : array) {
            out.add(item.asText());
        }
        return Collections.unmodifiableSet(out);
    }

    static RatchetResult evaluateRatchet(final Set<String> observedUncovered, final Set<String> baselineUncovered) {
        final List<String> newUncovered = new ArrayList<>();
        for (final String path : observedUncovered) {
            if (!baselineUncovered.contains(path)) {
                newUncovered.add(path);
            }
        }
        final List<String> staleBaseline = new ArrayList<>();
        for (final String path : baselineUncovered) {
            if (!observedUncovered.contains(path)) {
                staleBaseline.add(path);
            }
        }
        Collections.sort(newUncovered);
        Collections.sort(staleBaseline);
        return new RatchetResult(List.copyOf(newUncovered), List.copyOf(staleBaseline));
    }

    record ScanResult(int totalAsmVisitors, int directlyCovered, int packageCovered, Set<String> uncoveredVisitors) {}

    record RatchetResult(List<String> newUncovered, List<String> staleBaseline) {

        boolean isSuccess() {
            return newUncovered.isEmpty() && staleBaseline.isEmpty();
        }

        String formatFailureSummary(final ScanResult scan) {
            final StringBuilder sb = new StringBuilder();
            sb.append("ASM visitor contract coverage ratchet failed (total=")
                    .append(scan.totalAsmVisitors())
                    .append(", direct=")
                    .append(scan.directlyCovered())
                    .append(", package=")
                    .append(scan.packageCovered())
                    .append(", uncovered=")
                    .append(scan.uncoveredVisitors().size())
                    .append("):\n");
            if (!newUncovered.isEmpty()) {
                sb.append("  New uncovered ASM visitors (bind to a verified BytecodeContract or ReviewedMethodShape) (")
                        .append(newUncovered.size())
                        .append("):\n");
                for (final String entry : newUncovered) {
                    sb.append("    - ").append(entry).append('\n');
                }
            }
            if (!staleBaseline.isEmpty()) {
                sb.append("  Stale uncoveredAsmVisitors baseline entries (remove now-covered entries from baseline) (")
                        .append(staleBaseline.size())
                        .append("):\n");
                for (final String entry : staleBaseline) {
                    sb.append("    - ").append(entry).append('\n');
                }
            }
            return sb.toString().trim();
        }
    }
}
