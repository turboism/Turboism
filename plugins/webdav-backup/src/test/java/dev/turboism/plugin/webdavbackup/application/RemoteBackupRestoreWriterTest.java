package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RemoteBackupRestoreWriterTest {

    @TempDir
    Path tempDir;

    private HttpServer server;
    private volatile byte[] responseBody = new byte[0];
    private volatile int responseStatus = 200;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if (responseStatus != 200) {
                exchange.sendResponseHeaders(responseStatus, -1);
                exchange.close();
                return;
            }
            final byte[] bytes = responseBody;
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private WebDavSyncTarget newTarget() {
        final WebDavConfig config = new WebDavConfig(
                true,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "",
                "",
                "/backup",
                true,
                0,
                0,
                10);
        return new WebDavSyncTarget(config, msg -> {});
    }

    @Test
    void restoresToTargetDirectoryThroughTemporaryFile() throws Exception {
        final Path restoreDir = tempDir.resolve("restored");
        final byte[] payload = "model-snapshot-bytes-v1".getBytes(StandardCharsets.UTF_8);
        responseBody = payload;

        try (WebDavSyncTarget target = newTarget()) {
            final RemoteBackupEntry entry = new RemoteBackupEntry("miku_rig_02.cmo3", payload.length, Optional.empty());
            final RemoteBackupRestoreWriter.RestoredCopy copy =
                    RemoteBackupRestoreWriter.restoreCopy(target, entry, restoreDir);

            assertEquals(restoreDir.resolve("miku_rig_02.cmo3"), copy.savedPath());
            assertEquals("miku_rig_02.cmo3", copy.fileName());
            assertEquals(payload.length, copy.bytesWritten());
            assertArrayEquals(payload, Files.readAllBytes(copy.savedPath()));
            assertEquals(List.of("miku_rig_02.cmo3"), fileNamesIn(restoreDir));
        }
    }

    @Test
    void neverOverwritesExistingFileAndAppendsUniqueCopySuffixBeforeExtension() throws Exception {
        final Path restoreDir = tempDir.resolve("restored");
        Files.createDirectories(restoreDir);
        final Path original = restoreDir.resolve("haru_v4.cmo3");
        Files.writeString(original, "original-local-content");

        try (WebDavSyncTarget target = newTarget()) {
            responseBody = "copy-one".getBytes(StandardCharsets.UTF_8);
            final RemoteBackupRestoreWriter.RestoredCopy firstCopy = RemoteBackupRestoreWriter.restoreCopy(
                    target, new RemoteBackupEntry("haru_v4.cmo3", responseBody.length, Optional.empty()), restoreDir);

            responseBody = "copy-two".getBytes(StandardCharsets.UTF_8);
            final RemoteBackupRestoreWriter.RestoredCopy secondCopy = RemoteBackupRestoreWriter.restoreCopy(
                    target, new RemoteBackupEntry("haru_v4.cmo3", responseBody.length, Optional.empty()), restoreDir);

            assertEquals(
                    "original-local-content", Files.readString(original), "existing file must never be overwritten");
            assertEquals(restoreDir.resolve("haru_v4-copy-1.cmo3"), firstCopy.savedPath());
            assertEquals("haru_v4-copy-1.cmo3", firstCopy.fileName());
            assertEquals("copy-one", Files.readString(firstCopy.savedPath()));
            assertEquals(restoreDir.resolve("haru_v4-copy-2.cmo3"), secondCopy.savedPath());
            assertEquals("haru_v4-copy-2.cmo3", secondCopy.fileName());
            assertEquals("copy-two", Files.readString(secondCopy.savedPath()));
        }
    }

    @Test
    void appendsUniqueCopySuffixForFilesWithoutExtension() throws Exception {
        final Path restoreDir = tempDir.resolve("restored");
        Files.createDirectories(restoreDir);
        Files.writeString(restoreDir.resolve("snapshot"), "existing");

        try (WebDavSyncTarget target = newTarget()) {
            responseBody = "new-bytes".getBytes(StandardCharsets.UTF_8);
            final RemoteBackupRestoreWriter.RestoredCopy copy = RemoteBackupRestoreWriter.restoreCopy(
                    target, new RemoteBackupEntry("snapshot", -1L, Optional.empty()), restoreDir);

            assertEquals(restoreDir.resolve("snapshot-copy-1"), copy.savedPath());
            assertEquals("new-bytes", Files.readString(copy.savedPath()));
            assertEquals("existing", Files.readString(restoreDir.resolve("snapshot")));
        }
    }

    @Test
    void cleansUpTempFileOnSizeMismatchOrHttpFailure() throws Exception {
        final Path restoreDir = tempDir.resolve("restored");
        responseBody = "short".getBytes(StandardCharsets.UTF_8);

        try (WebDavSyncTarget target = newTarget()) {
            assertThrows(
                    IOException.class,
                    () -> RemoteBackupRestoreWriter.restoreCopy(
                            target, new RemoteBackupEntry("broken.cmo3", 100L, Optional.empty()), restoreDir));

            assertFalse(Files.exists(restoreDir.resolve("broken.cmo3")), "size mismatch must not leave final file");
            assertTrue(fileNamesIn(restoreDir).isEmpty(), "temp file must be cleaned up after size mismatch");

            responseStatus = 404;
            assertThrows(
                    IllegalStateException.class,
                    () -> RemoteBackupRestoreWriter.restoreCopy(
                            target, new RemoteBackupEntry("missing.cmo3", -1L, Optional.empty()), restoreDir));
            assertTrue(fileNamesIn(restoreDir).isEmpty(), "temp file must be cleaned up after HTTP failure");
        }
    }

    private static List<String> fileNamesIn(final Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }
}
