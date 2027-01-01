package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PermissionConvergenceRatchetEvaluatorTest {

    @TempDir
    Path tempDir;

    @Test
    void passesWhenCountsAndLinesMatchExactCeilings() throws IOException {
        writePermissionChecked("PermissionCheckedAlpha.java", 10);
        writePermissionChecked("PermissionCheckedBeta.java", 20);
        writeExplicitDomain("enum ExplicitDomain {\n    NONE,\n    APPEARANCE_MODEL,\n    CUBISM_EDIT\n}\n");

        var spec = new PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet(
                "runtime/src/main/java",
                2,
                20,
                "runtime/src/main/java/dev/turboism/script/gateway/GatewayPermissionPrimitives.java",
                2);

        assertEquals(List.of(), PermissionConvergenceRatchetEvaluator.evaluate(tempDir, spec, true));
    }

    @Test
    void rejectsNewPermissionCheckedFileLineOverflowAndNewExplicitDomainBranch() throws IOException {
        writePermissionChecked("PermissionCheckedAlpha.java", 10);
        writePermissionChecked("PermissionCheckedBeta.java", 25);
        writePermissionChecked("PermissionCheckedGamma.java", 5);
        writeExplicitDomain(
                "enum ExplicitDomain {\n    NONE,\n    APPEARANCE_MODEL,\n    CUBISM_EDIT,\n    LEAKED_BRANCH\n}\n");

        var spec = new PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet(
                "runtime/src/main/java",
                2,
                20,
                "runtime/src/main/java/dev/turboism/script/gateway/GatewayPermissionPrimitives.java",
                2);

        List<String> violations = PermissionConvergenceRatchetEvaluator.evaluate(tempDir, spec, true);
        assertEquals(
                3, violations.size(), "Expected file-count, line-count, and ExplicitDomain violations: " + violations);
        assertTrue(violations.get(0).contains("PermissionChecked*.java files"));
        assertTrue(violations.get(1).contains("PermissionCheckedBeta.java"));
        assertTrue(violations.get(2).contains("ExplicitDomain"));
    }

    @Test
    void requiresTighteningWhenCountsDropBelowCeilingsInExactMode() throws IOException {
        writePermissionChecked("PermissionCheckedAlpha.java", 10);
        writeExplicitDomain("enum ExplicitDomain {\n    NONE,\n    CUBISM_EDIT\n}\n");

        var spec = new PermissionConvergenceRatchetEvaluator.PermissionConvergenceRatchet(
                "runtime/src/main/java",
                2,
                20,
                "runtime/src/main/java/dev/turboism/script/gateway/GatewayPermissionPrimitives.java",
                2);

        List<String> violations = PermissionConvergenceRatchetEvaluator.evaluate(tempDir, spec, true);
        assertEquals(2, violations.size(), "Expected tightening notices: " + violations);
        assertTrue(violations.get(0).contains("can be tightened"));
        assertTrue(violations.get(1).contains("can be tightened"));
        assertEquals(List.of(), PermissionConvergenceRatchetEvaluator.evaluate(tempDir, spec, false));
    }

    private void writePermissionChecked(final String fileName, final int lineCount) throws IOException {
        Path file = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism/permission/" + fileName);
        Files.createDirectories(file.getParent());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lineCount; i++) {
            sb.append("// line ").append(i + 1).append('\n');
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    private void writeExplicitDomain(final String enumSource) throws IOException {
        Path file =
                tempDir.resolve("runtime/src/main/java/dev/turboism/script/gateway/GatewayPermissionPrimitives.java");
        Files.createDirectories(file.getParent());
        Files.writeString(
                file, "final class GatewayPermissionPrimitives {\n" + enumSource + "}\n", StandardCharsets.UTF_8);
    }
}
