package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.webdavbackup.TestBackupArtifactHandle;
import dev.turboism.sdk.plugin.Registration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class WebDavSyncHistoryTest {

    @Test
    void ringBufferEvictsOldestEntriesAndOrdersNewestFirst() {
        final WebDavSyncHistory history = new WebDavSyncHistory(3);
        final AtomicInteger notifications = new AtomicInteger();
        final Registration listener = history.addListener(notifications::incrementAndGet);

        history.recordSuccess("a.cmo3", 100);
        history.recordFailure("b.cmo3", 200, "auth error", null);
        history.recordSuccess("c.cmo3", 300);
        history.recordSuccess("d.cmo3", 400);

        final List<WebDavSyncEvent> snapshot = history.snapshot();
        assertEquals(3, snapshot.size());
        assertEquals(
                List.of("d.cmo3", "c.cmo3", "b.cmo3"),
                snapshot.stream().map(WebDavSyncEvent::fileName).toList());
        assertEquals(4, notifications.get());

        listener.close();
        history.recordSuccess("e.cmo3", 500);
        assertEquals(4, notifications.get(), "closed listener must not receive further updates");
    }

    @Test
    void retainsOnlyNonTemporaryRetryHandlesAndClearsOnUnload() throws Exception {
        final WebDavSyncHistory history = new WebDavSyncHistory(5);
        final Path nonTempDir = Files.createTempDirectory("host-backup-");
        final Path nonTempFile = nonTempDir.resolve("host.cmo3");
        Files.writeString(nonTempFile, "data");
        final Path tempDir = Files.createTempDirectory("turboism-backup-");
        final Path tempFile = tempDir.resolve("temp.cmo3");
        Files.writeString(tempFile, "data");

        final WebDavSyncEvent nonTempEvent =
                history.recordFailure("host.cmo3", 4, "failed", TestBackupArtifactHandle.of(nonTempFile));
        final WebDavSyncEvent tempEvent =
                history.recordFailure("temp.cmo3", 4, "failed", TestBackupArtifactHandle.of(tempFile));

        assertTrue(history.retryHandle(nonTempEvent.id()).isPresent());
        assertFalse(history.retryHandle(tempEvent.id()).isPresent(), "temporary handles must not be retained");

        history.clearRetryHandles();
        assertFalse(history.retryHandle(nonTempEvent.id()).isPresent());
    }
}
