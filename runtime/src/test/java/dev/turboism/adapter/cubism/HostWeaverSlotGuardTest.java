package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static architecture guard enforcing that host-method ASM weavers under
 * {@code runtime/src/main/java/dev/turboism/adapter/} never hardcode local variable slots
 * {@code >= 4}.
 *
 * <p>Host-method weavers must read host parameter/local bindings from
 * {@link dev.turboism.mapping.verification.contract.BytecodeContractTable} and allocate scratch locals
 * through {@link dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator}. Synthetic-class
 * emitters that generate complete classes and own their full stack frames are excluded.</p>
 */
class HostWeaverSlotGuardTest {

    private static final Path ADAPTER_ROOT = Paths.get("src/main/java/dev/turboism/adapter");

    private static final int MAX_IMPLICIT_PARAMETER_SLOT = 3;

    /**
     * Synthetic-class emitters that define new classes from scratch and own their entire
     * local-variable frame layout.
     */
    private static final Set<String> SYNTHETIC_CLASS_EMITTERS = Set.of(
            "cubism/optimization/camera/CameraMatrixCacheBridge.java",
            "cubism/optimization/geometry/MatrixScratchAccessorEmitter.java",
            "cubism/optimization/renderpass/RenderPassTraversalBridge.java",
            "cubism/optimization/scenehandler/SceneHandlerCacheBridge.java",
            "cubism/optimization/warpdeform/hostops/EditSubtreeCompiledAccessors.java",
            "cubism/optimization/warpdeform/hostops/EditSubtreeHostOpsEmitter.java",
            "cubism/optimization/warpdeform/hostops/EditSubtreeOverlayAndKeyformEmitter.java");

    /**
     * Shrinking migration allowlist for host-method weavers (burned down to zero).
     */
    private static final Set<String> MIGRATION_ALLOWLIST = Set.of();

    private static final Pattern VISIT_VAR_INSN_LITERAL =
            Pattern.compile("\\bvisitVarInsn\\s*\\([^,]+,\\s*(\\d+)\\s*\\)");

    private static final Pattern VISIT_IINC_INSN_LITERAL = Pattern.compile("\\bvisitIincInsn\\s*\\(\\s*(\\d+)\\s*,");

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\r\\n]*");

    @Test
    void hostMethodWeaversDoNotHardcodeLocalSlotsAtOrAboveFour() throws IOException {
        assertTrue(Files.isDirectory(ADAPTER_ROOT), "Adapter source directory must exist: " + ADAPTER_ROOT);

        final List<String> violations = new ArrayList<>();
        final Set<String> filesWithHits = new TreeSet<>();

        final List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(ADAPTER_ROOT)) {
            javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }

        for (final Path file : javaFiles) {
            final String rel = ADAPTER_ROOT.relativize(file).toString().replace('\\', '/');
            if (SYNTHETIC_CLASS_EMITTERS.contains(rel)) {
                continue;
            }
            final String content = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            final List<String> fileViolations = findHardcodedSlots(rel, content);
            if (!fileViolations.isEmpty()) {
                filesWithHits.add(rel);
                if (!MIGRATION_ALLOWLIST.contains(rel)) {
                    violations.addAll(fileViolations);
                }
            }
        }

        final List<String> staleAllowlistEntries = MIGRATION_ALLOWLIST.stream()
                .filter(entry -> !filesWithHits.contains(entry))
                .sorted()
                .toList();

        assertTrue(
                violations.isEmpty(),
                "Host-method weavers must not hardcode local variable slots >= 4 (use BytecodeContractTable "
                        + "hostSlots and DynamicLocalAllocator instead):\n  "
                        + String.join("\n  ", violations));
        assertTrue(
                staleAllowlistEntries.isEmpty(),
                "Remove migrated files from MIGRATION_ALLOWLIST: " + staleAllowlistEntries);
    }

    private static List<String> findHardcodedSlots(final String relPath, final String content) {
        final List<String> hits = new ArrayList<>();
        collectMatches(relPath, content, VISIT_VAR_INSN_LITERAL, "visitVarInsn", hits);
        collectMatches(relPath, content, VISIT_IINC_INSN_LITERAL, "visitIincInsn", hits);
        return hits;
    }

    private static void collectMatches(
            final String relPath,
            final String content,
            final Pattern pattern,
            final String callName,
            final List<String> hits) {
        final Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            final int slot = Integer.parseInt(matcher.group(1));
            if (slot > MAX_IMPLICIT_PARAMETER_SLOT) {
                final int line = countLines(content, matcher.start());
                hits.add(relPath + ":" + line + " hardcodes local slot " + slot + " in " + callName);
            }
        }
    }

    private static String stripComments(final String source) {
        final String withoutBlock = BLOCK_COMMENT.matcher(source).replaceAll(match -> {
            final String text = match.group();
            final StringBuilder newlines = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    newlines.append('\n');
                }
            }
            return newlines.toString();
        });
        return LINE_COMMENT.matcher(withoutBlock).replaceAll("");
    }

    private static int countLines(final String text, final int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
