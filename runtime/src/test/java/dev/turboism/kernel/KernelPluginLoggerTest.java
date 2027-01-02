package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.kernel.logging.KernelPluginLogger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KernelPluginLoggerTest {

    @TempDir
    Path temporary;

    @Test
    void automaticallyAttachesPluginIdToHostAndSessionRecords() throws Exception {
        final Path file = temporary.resolve("turboism.log");
        final List<String> hostRecords = new ArrayList<>();
        try (KernelLog log = new KernelLog(
                file,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) ->
                        hostRecords.add("[" + level + "][" + component + "] " + message))) {
            new KernelPluginLogger(log, "this-is-a-plugin").info("some msg");
        }

        assertEquals(List.of("[INFO][this-is-a-plugin] some msg"), hostRecords);
        assertTrue(Files.readString(file).contains("1970-01-01T00:00:00Z [INFO] [this-is-a-plugin] some msg"));
    }
}
