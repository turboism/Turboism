package dev.turboism.runtime.env;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class HostOperatingSystemTest {

    @Test
    void classifiesWindowsMacLinuxAndUnknown() {
        assertTrue(HostOperatingSystem.isWindows("Windows 11"));
        assertTrue(HostOperatingSystem.isWindows("windows server 2022"));
        assertFalse(HostOperatingSystem.isWindows("Linux"));
        assertFalse(HostOperatingSystem.isWindows(null));

        assertTrue(HostOperatingSystem.isMac("Mac OS X"));
        assertTrue(HostOperatingSystem.isMac("Darwin"));
        assertFalse(HostOperatingSystem.isMac("Windows 10"));
        assertFalse(HostOperatingSystem.isMac(null));

        assertTrue(HostOperatingSystem.isLinux("Linux"));
        assertTrue(HostOperatingSystem.isLinux("GNU/Linux"));
        assertFalse(HostOperatingSystem.isLinux("Mac OS X"));
        assertFalse(HostOperatingSystem.isLinux(null));

        assertNotNull(HostOperatingSystem.osName());
    }
}
