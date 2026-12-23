package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProcessMemorySamplerTest {

    @Test
    void parsesLinuxProcStatusVmRssInBytes() {
        final String status = """
                Name:\tjava
                State:\tS (sleeping)
                VmPeak:\t4194304 kB
                VmRSS:\t  524288 kB
                Threads:\t24
                """;
        assertEquals(524_288L * 1024L, ProcessMemorySampler.parseLinuxProcStatusRssBytes(status));
        assertEquals(
                ProcessMemorySampler.UNAVAILABLE_BYTES,
                ProcessMemorySampler.parseLinuxProcStatusRssBytes("Name:\tjava\nThreads:\t4\n"));
        assertEquals(
                ProcessMemorySampler.UNAVAILABLE_BYTES,
                ProcessMemorySampler.parseLinuxProcStatusRssBytes("VmRSS:\tnot-a-number\n"));
        assertEquals(ProcessMemorySampler.UNAVAILABLE_BYTES, ProcessMemorySampler.parseLinuxProcStatusRssBytes(null));
    }

    @Test
    void parsesPosixPsAndWindowsTasklistRssInBytes() {
        assertEquals(262_144L * 1024L, ProcessMemorySampler.parsePosixPsRssBytes("  262144 \n"));
        assertEquals(ProcessMemorySampler.UNAVAILABLE_BYTES, ProcessMemorySampler.parsePosixPsRssBytes("   "));

        final String windowsCsv = "\"java.exe\",\"12345\",\"Console\",\"1\",\"1,048,576 K\"\r\n";
        assertEquals(1_048_576L * 1024L, ProcessMemorySampler.parseWindowsTasklistCsvRssBytes(windowsCsv));
        assertEquals(
                ProcessMemorySampler.UNAVAILABLE_BYTES,
                ProcessMemorySampler.parseWindowsTasklistCsvRssBytes("INFO: No tasks are running"));
    }

    @Test
    void memorySampleDegradesGracefullyWhenProcessRssIsUnavailable() {
        final var withRss =
                new ProcessMemorySampler.MemorySample(100L * 1024 * 1024, 50L * 1024 * 1024, 300L * 1024 * 1024);
        assertTrue(withRss.hasProcessRss());
        assertEquals(150L * 1024 * 1024, withRss.totalJvmBytes());
        assertEquals(300L * 1024 * 1024, withRss.effectiveTotalBytes());

        final var withoutRss = new ProcessMemorySampler.MemorySample(100L * 1024 * 1024, 50L * 1024 * 1024, -42L);
        assertFalse(withoutRss.hasProcessRss());
        assertEquals(ProcessMemorySampler.UNAVAILABLE_BYTES, withoutRss.processRssBytes());
        assertEquals(150L * 1024 * 1024, withoutRss.effectiveTotalBytes());
    }

    @Test
    void platformSamplerReturnsPositiveJvmHeapAndNonHeapUsage() {
        final ProcessMemorySampler sampler = new ProcessMemorySampler();
        final ProcessMemorySampler.MemorySample sample = sampler.sample();
        assertTrue(sample.jvmHeapBytes() > 0L, "JVM heap bytes should be positive");
        assertTrue(sample.jvmNonHeapBytes() > 0L, "JVM non-heap bytes should be positive");
        assertTrue(
                sample.processRssBytes() == ProcessMemorySampler.UNAVAILABLE_BYTES || sample.processRssBytes() > 0L,
                "Process RSS must either be positive or UNAVAILABLE_BYTES");
    }
}
