package dev.turboism.plugin.acp.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentLocator;
import dev.turboism.plugin.acp.support.SystemProxyEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AcpProcessTransportTest {

    /** Observation window that lets a surviving child write at least one more heartbeat byte. */
    private static final long HEARTBEAT_SETTLE_MILLIS = 1500L;

    @TempDir
    Path temporaryDirectory;

    @Test
    void commandIsAnOpaqueArgvList() {
        assertEquals(
                java.util.List.of("C:\\Program Files\\agent.exe", "acp"),
                new AgentLaunchSpec(java.util.List.of("C:\\Program Files\\agent.exe", "acp"), temporaryDirectory)
                        .command());
        assertEquals(
                java.util.List.of("agent", "acp", "--model", "vendor/model with space"),
                new AgentLaunchSpec(
                                java.util.List.of("agent", "acp", "--model", "vendor/model with space"),
                                temporaryDirectory)
                        .command());
    }

    @Test
    void specValidationRejectsEmptyAndOversizedArgv() {
        assertThrows(
                IllegalArgumentException.class, () -> new AgentLaunchSpec(java.util.List.of(), temporaryDirectory));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentLaunchSpec(java.util.List.of("agent", ""), temporaryDirectory));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentLaunchSpec(java.util.List.of("agent", "x".repeat(5000)), temporaryDirectory));
    }

    @Test
    void posixProcessGroupLaunchPreservesOpaqueArgvAndFallsBackCleanly() {
        final java.util.List<String> argv =
                java.util.List.of("/opt/agent with space", "acp", "--arg", "a;b|$(whoami) 'quoted'");

        final AcpProcessTransport.LaunchCommand setsidLaunch = AcpProcessTransport.posixProcessGroupLaunch(
                argv, "Linux", AcpProcessTransport.PosixGroupLauncher.SETSID, "/usr/bin/setsid");
        assertTrue(setsidLaunch.processGroupIsolated());
        assertEquals(
                java.util.List.of(
                        "/usr/bin/setsid", "--", "/opt/agent with space", "acp", "--arg", "a;b|$(whoami) 'quoted'"),
                setsidLaunch.argv());

        final AcpProcessTransport.LaunchCommand perlLaunch = AcpProcessTransport.posixProcessGroupLaunch(
                argv, "Mac OS X", AcpProcessTransport.PosixGroupLauncher.PERL, "/usr/bin/perl");
        assertTrue(perlLaunch.processGroupIsolated());
        assertEquals("/usr/bin/perl", perlLaunch.argv().get(0));
        assertEquals("-MPOSIX=setsid", perlLaunch.argv().get(1));
        assertEquals("--", perlLaunch.argv().get(4));
        assertEquals(argv, perlLaunch.argv().subList(5, perlLaunch.argv().size()));

        final AcpProcessTransport.LaunchCommand pythonLaunch = AcpProcessTransport.posixProcessGroupLaunch(
                argv, "Linux", AcpProcessTransport.PosixGroupLauncher.PYTHON3, "/usr/bin/python3");
        assertTrue(pythonLaunch.processGroupIsolated());
        assertEquals("/usr/bin/python3", pythonLaunch.argv().get(0));
        assertEquals("-c", pythonLaunch.argv().get(1));
        assertEquals(argv, pythonLaunch.argv().subList(3, pythonLaunch.argv().size()));

        final AcpProcessTransport.LaunchCommand fallback = AcpProcessTransport.posixProcessGroupLaunch(
                argv, "Linux", AcpProcessTransport.PosixGroupLauncher.NONE, null);
        assertFalse(fallback.processGroupIsolated());
        assertEquals(argv, fallback.argv());

        final AcpProcessTransport.LaunchCommand windows = AcpProcessTransport.posixProcessGroupLaunch(
                argv, "Windows 11", AcpProcessTransport.PosixGroupLauncher.SETSID, "/usr/bin/setsid");
        assertFalse(windows.processGroupIsolated());
        assertEquals(argv, windows.argv());
    }

    @Test
    void processGroupSignalGuardRejectsInvalidAndHostPgid() {
        assertFalse(AcpProcessTransport.isSafeTargetProcessGroup(-1L));
        assertFalse(AcpProcessTransport.isSafeTargetProcessGroup(0L));
        assertFalse(AcpProcessTransport.isSafeTargetProcessGroup(1L));
        assertFalse(AcpProcessTransport.isSafeTargetProcessGroup(
                ProcessHandle.current().pid()));
    }

    @Test
    void startDoesNotSpawnBackgroundDescendantSamplerThread() throws Exception {
        final Path heartbeat = temporaryDirectory.resolve("no-sampler-heartbeat.txt");
        final Path fixture = shellShimTreeFixture("no-sampler-agent", heartbeat);

        final AcpProcessTransport transport = AcpProcessTransport.start(
                new AgentLaunchSpec(java.util.List.of(fixture.toString()), temporaryDirectory));
        try {
            awaitHeartbeat(heartbeat);
            final boolean samplerPresent = Thread.getAllStackTraces().keySet().stream()
                    .map(Thread::getName)
                    .anyMatch(name -> name != null && name.startsWith("turboism-acp-descendant-sampler-"));
            assertFalse(samplerPresent, "AcpProcessTransport must not create a background descendant sampler thread");
        } finally {
            transport.terminate(Duration.ofMillis(750));
        }
        assertHeartbeatFrozen(heartbeat, "descendant survived teardown");
    }

    /**
     * Guards the Windows regression where only {@code cmd.exe} was terminated and the CLI child
     * survived as an orphan.
     *
     * <p>The child appends to a heartbeat file, which is the only portable liveness signal: a batch
     * file cannot report its own PID. A frozen heartbeat after teardown proves that no process in
     * the launch tree survived.</p>
     */
    @Test
    void teardownTerminatesDescendantsSpawnedBehindAShellShim() throws Exception {
        final Path heartbeat = temporaryDirectory.resolve("shim-heartbeat.txt");
        final Path fixture = shellShimTreeFixture("shim-agent", heartbeat);

        final AcpProcessTransport transport = AcpProcessTransport.start(
                new AgentLaunchSpec(java.util.List.of(fixture.toString()), temporaryDirectory));
        try {
            awaitHeartbeat(heartbeat);
        } finally {
            transport.terminate(Duration.ofMillis(750));
        }
        final long settled = heartbeatSize(heartbeat);
        Thread.sleep(HEARTBEAT_SETTLE_MILLIS);
        assertEquals(
                settled,
                heartbeatSize(heartbeat),
                "a descendant survived teardown, so the shell shim leaked a child process");
    }

    @Test
    void validationBridgeRequiresTheSystemPropertyAndAJavaExecutable() {
        final AgentLaunchSpec javaExe = new AgentLaunchSpec(
                java.util.List.of("C:\\Program Files\\Live2D Cubism 5.3\\app\\jre\\bin\\java.exe"), temporaryDirectory);
        final AgentLaunchSpec plainExecutable = new AgentLaunchSpec(
                java.util.List.of(temporaryDirectory.resolve("agent.cmd").toString()), temporaryDirectory);
        try {
            System.clearProperty("turboism.acp.validation.bridge");
            assertFalse(AcpProcessTransport.validationJavaBridge(javaExe));
            System.setProperty("turboism.acp.validation.bridge", "true");
            assertTrue(AcpProcessTransport.validationJavaBridge(javaExe));
            assertFalse(AcpProcessTransport.validationJavaBridge(plainExecutable));
        } finally {
            System.clearProperty("turboism.acp.validation.bridge");
        }
    }

    @Test
    void validationBridgeRewritesCommandToTheBridgeLaunch() {
        try {
            System.setProperty("turboism.acp.validation.bridge", "true");
            System.setProperty("turboism.acp.validation.bridgeClassPath", "Z:\\home\\acp-fake-agent.jar");
            System.setProperty("turboism.acp.validation.bridgeConfig", "Z:\\home\\agent.properties");
            assertEquals(
                    java.util.List.of(
                            "C:\\jre\\java.exe",
                            "-Dturboism.acp.validation.bridgeConfig=Z:\\home\\agent.properties",
                            "-cp",
                            "Z:\\home\\acp-fake-agent.jar",
                            "acp",
                            "serve"),
                    AcpProcessTransport.command(
                            new AgentLaunchSpec(java.util.List.of("C:\\jre\\java.exe", "serve"), temporaryDirectory)));
        } finally {
            System.clearProperty("turboism.acp.validation.bridge");
            System.clearProperty("turboism.acp.validation.bridgeClassPath");
            System.clearProperty("turboism.acp.validation.bridgeConfig");
        }
    }

    @Test
    void validationBridgeFailsClosedWhenPropertiesAreMissing() {
        try {
            System.setProperty("turboism.acp.validation.bridge", "true");
            System.clearProperty("turboism.acp.validation.bridgeClassPath");
            System.clearProperty("turboism.acp.validation.bridgeConfig");
            final AgentLaunchSpec launch =
                    new AgentLaunchSpec(java.util.List.of("C:\\jre\\java.exe"), temporaryDirectory);
            assertThrows(IllegalStateException.class, () -> AcpProcessTransport.command(launch));
            System.setProperty("turboism.acp.validation.bridgeClassPath", "Z:\\home\\acp-fake-agent.jar");
            assertThrows(IllegalStateException.class, () -> AcpProcessTransport.command(launch));
        } finally {
            System.clearProperty("turboism.acp.validation.bridge");
            System.clearProperty("turboism.acp.validation.bridgeClassPath");
            System.clearProperty("turboism.acp.validation.bridgeConfig");
        }
    }

    @Test
    void validationBridgeStripsInheritedJavaOptionVariables() {
        final java.util.Map<String, String> environment = new java.util.LinkedHashMap<>();
        environment.put("JAVA_TOOL_OPTIONS", "-javaagent:x");
        environment.put("_JAVA_OPTIONS", "-Xmx1g");
        environment.put("jdk_java_options", "-Dy=1");
        environment.put("PATH", "/bin");
        AcpProcessTransport.stripJavaOptionVariables(environment);
        assertEquals(java.util.Map.of("PATH", "/bin"), environment);
    }

    @Test
    void propagatesSystemProxyAndLoopbackBypassWhenUnset() {
        final java.net.ProxySelector httpSelector = fixedProxySelector(new java.net.Proxy(
                java.net.Proxy.Type.HTTP, java.net.InetSocketAddress.createUnresolved("127.0.0.1", 7897)));
        final java.util.Map<String, String> windowsEnv = new java.util.LinkedHashMap<>();
        windowsEnv.put("no_proxy", "corp.internal");
        SystemProxyEnvironment.apply(windowsEnv, httpSelector, true);
        assertEquals("http://127.0.0.1:7897", windowsEnv.get("HTTP_PROXY"));
        assertEquals("http://127.0.0.1:7897", windowsEnv.get("HTTPS_PROXY"));
        assertEquals("corp.internal,localhost,127.0.0.1,::1", windowsEnv.get("no_proxy"));
        assertFalse(windowsEnv.containsKey("http_proxy"));

        final java.net.ProxySelector socksSelector = fixedProxySelector(new java.net.Proxy(
                java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress.createUnresolved("::1", 1080)));
        final java.util.Map<String, String> unixEnv = new java.util.LinkedHashMap<>();
        SystemProxyEnvironment.apply(unixEnv, socksSelector, false);
        assertEquals("socks5://[::1]:1080", unixEnv.get("HTTPS_PROXY"));
        assertEquals("socks5://[::1]:1080", unixEnv.get("https_proxy"));
        assertEquals("localhost,127.0.0.1,::1", unixEnv.get("NO_PROXY"));
        assertEquals("localhost,127.0.0.1,::1", unixEnv.get("no_proxy"));

        final java.util.Map<String, String> directEnv = new java.util.LinkedHashMap<>();
        SystemProxyEnvironment.apply(directEnv, fixedProxySelector(java.net.Proxy.NO_PROXY), true);
        assertTrue(directEnv.isEmpty());
    }

    @Test
    void preservesExplicitProxyEnvironmentVariables() {
        final java.net.ProxySelector systemSelector = fixedProxySelector(new java.net.Proxy(
                java.net.Proxy.Type.HTTP, java.net.InetSocketAddress.createUnresolved("127.0.0.1", 7897)));

        final java.util.Map<String, String> withAllProxy = new java.util.LinkedHashMap<>();
        withAllProxy.put("all_proxy", "socks5://127.0.0.1:1080");
        SystemProxyEnvironment.apply(withAllProxy, systemSelector, true);
        assertEquals(java.util.Map.of("all_proxy", "socks5://127.0.0.1:1080"), withAllProxy);

        final java.util.Map<String, String> withHttpsOnly = new java.util.LinkedHashMap<>();
        withHttpsOnly.put("https_proxy", "http://127.0.0.1:9000");
        SystemProxyEnvironment.apply(withHttpsOnly, systemSelector, true);
        assertEquals("http://127.0.0.1:9000", withHttpsOnly.get("https_proxy"));
        assertEquals("http://127.0.0.1:7897", withHttpsOnly.get("HTTP_PROXY"));
        assertEquals("localhost,127.0.0.1,::1", withHttpsOnly.get("NO_PROXY"));
    }

    @Test
    void configuredProxyBuildsEnvironmentOrDisablesWhenBlankOrInvalid() {
        final java.util.Map<String, String> bareHostPort =
                SystemProxyEnvironment.environmentForConfiguredProxy("127.0.0.1:7897", true);
        assertEquals("http://127.0.0.1:7897", bareHostPort.get("HTTP_PROXY"));
        assertEquals("http://127.0.0.1:7897", bareHostPort.get("HTTPS_PROXY"));
        assertEquals("http://127.0.0.1:7897", bareHostPort.get("ALL_PROXY"));
        assertEquals("localhost,127.0.0.1,::1", bareHostPort.get("NO_PROXY"));

        final java.util.Map<String, String> socksUnix =
                SystemProxyEnvironment.environmentForConfiguredProxy("socks5://[::1]:1080", false);
        assertEquals("socks5://[::1]:1080", socksUnix.get("ALL_PROXY"));
        assertEquals("socks5://[::1]:1080", socksUnix.get("all_proxy"));

        for (String invalid : java.util.List.of(
                "",
                "   ",
                "127.0.0.1",
                "127.0.0.1:0",
                "127.0.0.1:70000",
                "ftp://127.0.0.1:7897",
                "http://user:pass@127.0.0.1:7897",
                "http://127.0.0.1:7897/path")) {
            assertTrue(
                    SystemProxyEnvironment.environmentForConfiguredProxy(invalid, true)
                            .isEmpty(),
                    "Expected disabled proxy for: " + invalid);
        }
    }

    private static java.net.ProxySelector fixedProxySelector(final java.net.Proxy proxy) {
        return new java.net.ProxySelector() {
            @Override
            public java.util.List<java.net.Proxy> select(final java.net.URI uri) {
                return java.util.List.of(proxy);
            }

            @Override
            public void connectFailed(
                    final java.net.URI uri, final java.net.SocketAddress sa, final java.io.IOException ioe) {}
        };
    }

    /**
     * Verifies that cleanup reaches descendants that outlive the launch process.
     *
     * <p>On POSIX the launcher runs in an isolated process group so {@link AcpProcessTransport#terminate}
     * cleans up both child and grandchild even after the launcher exits. Windows uses teardown of a
     * fast-exiting shim parent.</p>
     */
    @Test
    void processGroupCleanupTerminatesChildAndGrandchildAfterParentExit() throws Exception {
        if (AgentLocator.isWindows()) {
            assertFastExitingShimParentLeavesNoDescendant();
            return;
        }
        final Path childPid = temporaryDirectory.resolve("late-child.pid");
        final Path grandchildPid = temporaryDirectory.resolve("late-grandchild.pid");
        final Path childScript = temporaryDirectory.resolve("late-child.sh");
        Files.writeString(childScript, """
            #!/bin/sh
            trap '' TERM
            sleep 0.2
            sh -c 'trap "" TERM; while :; do sleep 1; done' &
            grandchild=$!
            printf '%s' "$grandchild" > "$1"
            while :; do sleep 1; done
            """);
        childScript.toFile().setExecutable(true, true);
        final Path executable = temporaryDirectory.resolve("late fixture agent");
        Files.writeString(executable, """
            #!/bin/sh
            "%s" "%s" &
            printf '%%s' "$!" > "%s"
            sleep 1
            exit 0
            """.formatted(childScript, grandchildPid, childPid));
        executable.toFile().setExecutable(true, true);

        final AcpProcessTransport transport = AcpProcessTransport.start(
                new AgentLaunchSpec(java.util.List.of(executable.toString()), temporaryDirectory));
        long child = -1L;
        long grandchild = -1L;
        try {
            final OptionalLong publishedChild = awaitPid(childPid);
            assertTrue(publishedChild.isPresent(), "fixture child pid was not published");
            child = publishedChild.getAsLong();
            final ProcessHandle childHandle = ProcessHandle.of(child).orElseThrow();
            final OptionalLong publishedGrandchild = awaitPid(grandchildPid);
            assertTrue(publishedGrandchild.isPresent(), "fixture grandchild pid was not published");
            grandchild = publishedGrandchild.getAsLong();
            for (int attempt = 0; attempt < 400 && transport.isAlive(); attempt++) {
                Thread.sleep(5L);
            }
            assertFalse(transport.isAlive(), "fixture parent did not exit");
            transport.terminate(Duration.ofMillis(750));
            assertTrue(
                    awaitGone(childHandle, Duration.ofSeconds(5)),
                    "child survived process-group teardown after parent exit");
            assertTrue(
                    awaitGone(grandchild, Duration.ofSeconds(5)),
                    "grandchild survived process-group teardown after parent exit");
        } finally {
            killFixtureProcess(child);
            killFixtureProcess(grandchild);
            transport.terminate(Duration.ZERO);
        }
    }

    /**
     * Asserts that teardown removes the child of a shim parent that already exited.
     *
     * <p>The frozen heartbeat is the only portable proof: a batch file cannot report its own PID,
     * and any surviving writer would append at least one more byte.</p>
     */
    private void assertFastExitingShimParentLeavesNoDescendant() throws Exception {
        final Path heartbeat = temporaryDirectory.resolve("late-heartbeat.txt");
        final Path fixture = shellShimTreeFixture("late-shim-agent", heartbeat);

        final AcpProcessTransport transport = AcpProcessTransport.start(
                new AgentLaunchSpec(java.util.List.of(fixture.toString()), temporaryDirectory));
        try {
            awaitHeartbeat(heartbeat);
        } finally {
            transport.terminate(Duration.ofMillis(750));
        }
        assertHeartbeatFrozen(heartbeat, "a descendant survived teardown of a fast-exiting shim parent");
    }

    /**
     * Verifies that teardown force-kills a descendant that ignores the graceful request.
     *
     * <p>The child traps the graceful signal on POSIX and keeps running on Windows, so the frozen
     * heartbeat proves that teardown escalated instead of returning after the grace period.</p>
     */
    @Test
    void teardownForceKillsAChildThatIgnoresGracefulTermination() throws Exception {
        final Path heartbeat = temporaryDirectory.resolve("force-heartbeat.txt");
        final Path fixture = shellShimTreeFixture("force-agent", heartbeat);

        final AcpProcessTransport transport = AcpProcessTransport.start(
                new AgentLaunchSpec(java.util.List.of(fixture.toString()), temporaryDirectory));
        try {
            awaitHeartbeat(heartbeat);
        } finally {
            transport.terminate(Duration.ofMillis(100));
        }
        assertHeartbeatFrozen(heartbeat, "descendant survived a forcible teardown");
    }

    /**
     * Asserts that no process in the launch tree still writes to the heartbeat file.
     *
     * <p>A child writes faster than the observation window, so unchanged size proves the tree is
     * gone; a single surviving writer would add at least one byte.</p>
     */
    private static void assertHeartbeatFrozen(final Path heartbeat, final String message) throws InterruptedException {
        final long settled = heartbeatSize(heartbeat);
        Thread.sleep(HEARTBEAT_SETTLE_MILLIS);
        assertEquals(settled, heartbeatSize(heartbeat), message);
    }

    /**
     * Waits for a fixture to publish a non-empty pid.
     *
     * <p>The fixture creates the file before it writes the pid, so existence alone does not
     * mean publication. Reading an empty file used to fail this test on a loaded runner.</p>
     */
    private static OptionalLong awaitPid(final Path path) throws InterruptedException {
        for (int attempt = 0; attempt < 400; attempt++) {
            try {
                final String text = Files.readString(path).trim();
                if (!text.isEmpty()) return OptionalLong.of(Long.parseLong(text));
            } catch (IOException notYetWritten) {
                // The fixture creates the file before it writes the pid.
            }
            Thread.sleep(5L);
        }
        return OptionalLong.empty();
    }

    private static void killFixtureProcess(final long pid) {
        if (pid <= 0L) return;
        ProcessHandle.of(pid).filter(ProcessHandle::isAlive).ifPresent(ProcessHandle::destroyForcibly);
    }

    /**
     * Builds an agent fixture whose child keeps rewriting a heartbeat file until terminated.
     *
     * <p>A heartbeat is the only portable liveness signal here: a batch file cannot report its own
     * PID, and a frozen heartbeat proves that no process in the launch tree still writes.</p>
     */
    private Path shellShimTreeFixture(final String name, final Path heartbeat) throws java.io.IOException {
        final boolean windows = AgentLocator.isWindows();
        final Path child = temporaryDirectory.resolve(windows ? name + "-child.cmd" : name + "-child.sh");
        final Path fixture = temporaryDirectory.resolve(windows ? name + ".cmd" : name + ".sh");
        if (windows) {
            // A batch child appends one heartbeat byte per tick; ping supplies the tick delay.
            Files.writeString(
                    child,
                    "@echo off\r\n"
                            + ":loop\r\n"
                            + ">>\"%~dp0"
                            + heartbeat.getFileName()
                            + "\" echo .\r\n"
                            + "ping -n 2 127.0.0.1 >nul\r\n"
                            + "goto loop\r\n");
            Files.writeString(
                    fixture,
                    "@echo off\r\n"
                            + "start \"\" /b \"%~dp0"
                            + child.getFileName()
                            + "\"\"\r\n"
                            + "ping -n 300 127.0.0.1 >nul\r\n");
            return fixture;
        }
        final String escapedChild = shellQuote(child.toAbsolutePath().toString());
        final String escapedHeartbeat = shellQuote(heartbeat.toAbsolutePath().toString());
        Files.writeString(
                child,
                "#!/bin/sh\n"
                        + "trap '' TERM\n"
                        + "while :; do\n"
                        + "  printf '.' >> "
                        + escapedHeartbeat
                        + "\n"
                        + "  sleep 0.05\n"
                        + "done\n");
        child.toFile().setExecutable(true, true);
        Files.writeString(
                fixture,
                "#!/bin/sh\n" + "trap '' TERM\n" + "sh " + escapedChild + " &\n" + "while :; do sleep 1; done\n");
        fixture.toFile().setExecutable(true, true);
        return fixture;
    }

    private static String shellQuote(final String value) {
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }

    /** Waits until the heartbeat file exists and holds at least one byte. */
    private static long awaitHeartbeat(final Path heartbeat) throws InterruptedException {
        for (int attempt = 0; attempt < 4000; attempt++) {
            final long size = heartbeatSize(heartbeat);
            if (size > 0L) return size;
            Thread.sleep(5L);
        }
        throw new AssertionError("fixture child never wrote a heartbeat");
    }

    /** Reads the heartbeat size; a missing file reports 0 so growth comparisons stay simple. */
    private static long heartbeatSize(final Path heartbeat) {
        try {
            return Files.exists(heartbeat) ? Files.size(heartbeat) : 0L;
        } catch (java.io.IOException failure) {
            return 0L;
        }
    }

    private static boolean awaitGone(final long pid, final Duration timeout) throws InterruptedException {
        final ProcessHandle handle = ProcessHandle.of(pid).orElse(null);
        return handle == null || awaitGone(handle, timeout);
    }

    private static boolean awaitGone(final ProcessHandle handle, final Duration timeout) throws InterruptedException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (!handle.isAlive() || zombie(handle)) return true;
            Thread.sleep(10L);
        }
        return !handle.isAlive() || zombie(handle);
    }

    private static boolean zombie(final ProcessHandle handle) {
        final Path status = Path.of("/proc", Long.toString(handle.pid()), "status");
        if (!Files.isRegularFile(status)) return false;
        try {
            return Files.readAllLines(status).stream()
                    .anyMatch(line -> line.startsWith("State:") && line.contains("Z"));
        } catch (java.io.IOException ignored) {
            return false;
        }
    }
}
