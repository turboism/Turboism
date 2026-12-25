package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtocolIntakeChannelTest {

    @TempDir
    Path home;

    @Test
    void forwardsAuthenticatedLoopbackRequestAndCleansUpOnClose() throws Exception {
        final List<String> received = new CopyOnWriteArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);
        final ProtocolIntakeChannel channel = new ProtocolIntakeChannel(
                home,
                pluginId -> {
                    received.add(pluginId);
                    latch.countDown();
                },
                null);
        try {
            channel.start();
            assertTrue(Files.isRegularFile(channel.intakeFile()));
            final String metadata = Files.readString(channel.intakeFile(), StandardCharsets.UTF_8);
            assertTrue(metadata.contains("\"port\":" + channel.port()));
            assertTrue(metadata.contains("\"token\":\"" + channel.token() + "\""));

            assertEquals("ERR unauthorized", sendLine(channel.port(), "badtoken dev.turboism.plugin.demo"));
            assertEquals("ERR invalid-plugin-id", sendLine(channel.port(), channel.token() + " ../evil;calc"));
            assertEquals("OK", sendLine(channel.port(), channel.token() + " dev.turboism.plugin.demo"));
            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("dev.turboism.plugin.demo"), received);
        } finally {
            channel.close();
        }
        assertFalse(Files.exists(channel.intakeFile()));
    }

    @Test
    void consumesValidPendingHandoffFileOnStartup() throws Exception {
        final Path runtimeState = home.resolve("state").resolve("runtime");
        Files.createDirectories(runtimeState);
        final Path pending = runtimeState.resolve(ProtocolIntakeChannel.PENDING_FILE_NAME);
        Files.writeString(pending, "dev.turboism.plugin.pending-demo\n", StandardCharsets.UTF_8);

        final List<String> received = new CopyOnWriteArrayList<>();
        try (ProtocolIntakeChannel channel = new ProtocolIntakeChannel(home, received::add, null)) {
            channel.start();
            assertEquals(List.of("dev.turboism.plugin.pending-demo"), received);
            assertFalse(Files.exists(pending));
        }
    }

    @Test
    void rejectsMalformedPendingHandoffFileWithoutDispatch() throws Exception {
        final Path runtimeState = home.resolve("state").resolve("runtime");
        Files.createDirectories(runtimeState);
        final Path pending = runtimeState.resolve(ProtocolIntakeChannel.PENDING_FILE_NAME);
        Files.writeString(pending, "https://evil.example/payload.jar\n", StandardCharsets.UTF_8);

        final List<String> received = new CopyOnWriteArrayList<>();
        try (ProtocolIntakeChannel channel = new ProtocolIntakeChannel(home, received::add, null)) {
            channel.start();
            assertTrue(received.isEmpty());
            assertFalse(Files.exists(pending));
        }
    }

    private static String sendLine(final int port, final String line) throws Exception {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            socket.setSoTimeout(2_000);
            final BufferedWriter writer =
                    new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            final BufferedReader reader =
                    new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer.write(line);
            writer.write('\n');
            writer.flush();
            return reader.readLine();
        }
    }
}
