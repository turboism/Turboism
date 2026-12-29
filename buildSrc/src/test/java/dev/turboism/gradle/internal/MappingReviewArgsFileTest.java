package dev.turboism.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link MappingReviewArgsFile}. */
class MappingReviewArgsFileTest {

    @Test
    void readsDecodesUtf8ArgumentsAndDeletesFile(@TempDir Path tempDir) throws IOException {
        Path argsFile = tempDir.resolve("review.args");
        List<String> expected = List.of("--release", "5.3.02", "中文参数", "", "--output=/tmp/out");
        StringBuilder content = new StringBuilder();
        for (String arg : expected) {
            content.append(Base64.getEncoder().encodeToString(arg.getBytes(StandardCharsets.UTF_8)))
                    .append('\n');
        }
        Files.writeString(argsFile, content.toString(), StandardCharsets.US_ASCII);

        List<String> actual = MappingReviewArgsFile.readAndDelete(argsFile);
        assertEquals(expected, actual);
        assertFalse(Files.exists(argsFile));
    }

    @Test
    void readsEmptyFileAndDeletesIt(@TempDir Path tempDir) throws IOException {
        Path argsFile = tempDir.resolve("empty.args");
        Files.write(argsFile, new byte[0]);

        assertEquals(List.of(), MappingReviewArgsFile.readAndDelete(argsFile));
        assertFalse(Files.exists(argsFile));
    }

    @Test
    void rejectsMissingFileDirectoryAndSymlinkWithoutDeletingTarget(@TempDir Path tempDir) throws IOException {
        Path missing = tempDir.resolve("missing.args");
        GradleException missingEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(missing));
        assertTrue(missingEx.getMessage().contains("unavailable or not inspectable"));

        Path dir = tempDir.resolve("subdir");
        Files.createDirectory(dir);
        GradleException dirEx = assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(dir));
        assertTrue(dirEx.getMessage().contains("NOFOLLOW regular file"));

        Path target = tempDir.resolve("target.args");
        Files.writeString(target, Base64.getEncoder().encodeToString("ok".getBytes(StandardCharsets.UTF_8)) + "\n");
        Path link = tempDir.resolve("link.args");
        Files.createSymbolicLink(link, target);
        GradleException linkEx = assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(link));
        assertTrue(linkEx.getMessage().contains("NOFOLLOW regular file"));
        assertTrue(Files.exists(target));
        assertTrue(Files.exists(link));
    }

    @Test
    void rejectsCrLfLineEndingsAndDeletesArgsFile(@TempDir Path tempDir) throws IOException {
        Path argsFile = tempDir.resolve("crlf.args");
        String encoded = Base64.getEncoder().encodeToString("hello".getBytes(StandardCharsets.UTF_8));
        Files.writeString(argsFile, encoded + "\r\n", StandardCharsets.US_ASCII);

        GradleException ex = assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(argsFile));
        assertTrue(ex.getMessage().contains("LF line endings"));
        assertFalse(Files.exists(argsFile));
    }

    @Test
    void rejectsInvalidBase64NonCanonicalBase64AndInvalidUtf8(@TempDir Path tempDir) throws IOException {
        Path invalidB64 = tempDir.resolve("invalid-b64.args");
        Files.writeString(invalidB64, "!!!not-base64!!!\n", StandardCharsets.US_ASCII);
        GradleException invalidEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(invalidB64));
        assertTrue(invalidEx.getMessage().contains("Invalid Base64"));
        assertFalse(Files.exists(invalidB64));

        Path nonCanonical = tempDir.resolve("non-canonical.args");
        // "YQ" is "a" without canonical "==" padding.
        Files.writeString(nonCanonical, "YQ\n", StandardCharsets.US_ASCII);
        GradleException nonCanonEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(nonCanonical));
        assertTrue(nonCanonEx.getMessage().contains("Non-canonical Base64"));
        assertFalse(Files.exists(nonCanonical));

        Path badUtf8 = tempDir.resolve("bad-utf8.args");
        String encodedBadUtf8 = Base64.getEncoder().encodeToString(new byte[] {(byte) 0xFF, (byte) 0xFE});
        Files.writeString(badUtf8, encodedBadUtf8 + "\n", StandardCharsets.US_ASCII);
        GradleException utf8Ex =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(badUtf8));
        assertTrue(utf8Ex.getMessage().contains("Invalid UTF-8"));
        assertFalse(Files.exists(badUtf8));
    }

    @Test
    void rejectsOversizedFileTooManyLinesAndOversizedDecodedArgument(@TempDir Path tempDir) throws IOException {
        Path oversizedFile = tempDir.resolve("oversized.args");
        Files.write(oversizedFile, new byte[1024 * 1024 + 1]);
        GradleException sizeEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(oversizedFile));
        assertTrue(sizeEx.getMessage().contains("exceeds the byte limit"));

        Path tooManyLines = tempDir.resolve("many-lines.args");
        String oneArg = Base64.getEncoder().encodeToString("x".getBytes(StandardCharsets.UTF_8)) + "\n";
        Files.writeString(tooManyLines, oneArg.repeat(257), StandardCharsets.US_ASCII);
        GradleException linesEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(tooManyLines));
        assertTrue(linesEx.getMessage().contains("exceeds the line limit"));
        assertFalse(Files.exists(tooManyLines));

        Path oversizedArg = tempDir.resolve("oversized-arg.args");
        String bigPayload = Base64.getEncoder().encodeToString(new byte[64 * 1024 + 1]);
        Files.writeString(oversizedArg, bigPayload + "\n", StandardCharsets.US_ASCII);
        GradleException argEx =
                assertThrows(GradleException.class, () -> MappingReviewArgsFile.readAndDelete(oversizedArg));
        assertTrue(argEx.getMessage().contains("exceeds the decoded byte limit"));
        assertFalse(Files.exists(oversizedArg));
    }
}
