package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for package-private collaborators extracted from {@link PythonWorkerSandbox} and {@link PythonHostManager}. */
final class PythonWorkerSandboxCollaboratorsTest {

    @Test
    void macOsSeatbeltBuildsProfileAndResolvesProfileDirectory(@TempDir final Path tempDir) {
        final Path workDir = tempDir.resolve("worker");
        final Path sdkDir = tempDir.resolve("sdk");
        final Path sockDir = tempDir.resolve("sock");
        final Path resolved = MacOsSeatbeltSandbox.resolveProfileDirectory(workDir, workDir.resolve("inside"));
        assertFalse(resolved.startsWith(workDir.toAbsolutePath().normalize()));

        final String profile = MacOsSeatbeltSandbox.buildProfile(
                workDir, sdkDir, sockDir, tempDir, PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE, null);
        assertTrue(profile.contains("(version 1)"));
        assertTrue(profile.contains("(deny file-write*)"));
        assertTrue(profile.contains("(deny network-outbound)"));
        assertTrue(profile.contains("(allow network-outbound (local unix-socket))"));
        assertTrue(profile.contains("(deny process-fork)"));
    }

    @Test
    void linuxSandboxParsesKernelVersionAndLoopbackEndpoints() {
        assertTrue(LinuxWorkerSandbox.isKernelAtLeast("6.7.0-generic", 6, 7));
        assertTrue(LinuxWorkerSandbox.isKernelAtLeast("6.12.1", 6, 7));
        assertFalse(LinuxWorkerSandbox.isKernelAtLeast("6.6.99", 6, 7));
        assertFalse(LinuxWorkerSandbox.isKernelAtLeast("", 6, 7));
        assertFalse(LinuxWorkerSandbox.isKernelAtLeast(null, 6, 7));

        assertTrue(LinuxWorkerSandbox.isLoopbackTcpEndpoint("tcp://127.0.0.1:12345"));
        assertFalse(LinuxWorkerSandbox.isLoopbackTcpEndpoint("unix:///tmp/worker.sock"));
        assertFalse(LinuxWorkerSandbox.isLoopbackTcpEndpoint(null));
    }

    @Test
    void stderrTailBufferBoundsLineCountAndLength() {
        final PythonWorkerStderrTailBuffer tail = new PythonWorkerStderrTailBuffer(2, 5);
        tail.append("1234567");
        tail.append("abcdef");
        tail.append("xy");
        assertEquals("abcde | xy", tail.formatSummary());
    }

    @Test
    void hostManagerStateBuildsHelloAckAndValidatesSubscribers() {
        final Map<String, Object> ack = PythonHostManagerState.buildHelloAckFrame(
                new PythonHostManager.HelloHandshakeResult(true, "bwrap", 3, true));
        assertEquals("HELLO_ACK", ack.get("t"));
        assertEquals(3, ack.get("v"));
        assertEquals(Boolean.TRUE, ack.get("syncRequired"));
        assertEquals(PythonHostManager.HOST_CAPABILITIES, ack.get("capabilities"));

        PythonHostManagerState.validateDiscoveredSubscriber("dev.Event", null, null, "mod:fn");
        PythonHostManagerState.validateDiscoveredSubscriber("dev.Event", "prov", "evt", "mod:fn");
    }
}
