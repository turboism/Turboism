package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mesh.RuntimeMeshToolRegistry;
import dev.turboism.adapter.cubism.modeling.RuntimeModelingToolRegistry;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.automesh.RuntimeAutoMeshAlgorithmRegistry;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.kernel.context.CorePluginContext;
import dev.turboism.kernel.wiring.KernelPluginContextFactory;
import dev.turboism.kernel.wiring.PluginContextBundle;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginRuntimeParityTest {

    @TempDir
    Path tempDir;

    @Test
    void discoveryRejectsRetiredIdAndEventContractsForPythonPlugins() throws Exception {
        final Path home = tempDir.resolve("discovery-home");
        final Path plugins = home.resolve("plugins");

        final Path retiredDir = plugins.resolve("retired-py");
        Files.createDirectories(retiredDir);
        Files.writeString(retiredDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(retiredDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.turboism.plugin.logfilter",
                  "name": "Retired Python Plugin",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools"
                }
                """, StandardCharsets.UTF_8);

        final Path contractDir = plugins.resolve("contract-py");
        Files.createDirectories(contractDir);
        Files.writeString(contractDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(contractDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 5,
                  "id": "dev.turboism.test.contract-py",
                  "name": "Contract Python Plugin",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "eventContracts": [
                    {
                      "id": "acme.events",
                      "version": "1.0.0",
                      "artifact": "META-INF/turboism/contracts/acme-events-1.0.0.jar",
                      "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        final Path embeddedContractDir = plugins.resolve("embedded-contract-py");
        Files.createDirectories(embeddedContractDir.resolve("META-INF/turboism/contracts"));
        Files.writeString(embeddedContractDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.write(embeddedContractDir.resolve("META-INF/turboism/contracts/undeclared.jar"), new byte[] {0, 1});
        Files.writeString(embeddedContractDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.turboism.test.embedded-contract-py",
                  "name": "Embedded Contract Python Plugin",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools"
                }
                """, StandardCharsets.UTF_8);

        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final Map<String, PreviewPluginCandidate> candidates =
                    new KernelPluginDiscovery(plugins, log).discover(failures);
            assertTrue(candidates.isEmpty());
        }

        assertEquals(3, failures.size());
        assertTrue(failures.stream()
                .anyMatch(f ->
                        "dev.turboism.plugin.logfilter".equals(f.pluginId()) && "PLUGIN_RETIRED_ID".equals(f.code())));
        assertTrue(failures.stream()
                .anyMatch(f -> "dev.turboism.test.contract-py".equals(f.pluginId())
                        && "PLUGIN_CONTRACT_ARTIFACTS_REMOVED".equals(f.code())));
        assertTrue(failures.stream()
                .anyMatch(f -> "dev.turboism.test.embedded-contract-py".equals(f.pluginId())
                        && "PLUGIN_CONTRACT_ARTIFACTS_REMOVED".equals(f.code())));
    }

    @Test
    void pythonPluginReceivesCapabilityToolRegistriesAndDirectoryBackedLocalization() throws Exception {
        final Path home = tempDir.resolve("context-home");
        final Path plugins = home.resolve("plugins");
        final Path pluginDir = plugins.resolve("py-tools");
        Files.createDirectories(pluginDir.resolve("i18n"));
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("i18n/messages.properties"),
                "plugin.name=Python Tools\ngreeting=Hello from base\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("i18n/messages_ja.properties"),
                "plugin.name=Pythonツール\ngreeting=こんにちは\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("plugin.json"),
                """
                {
                  "schemaVersion": 3,
                  "id": "dev.turboism.test.py-tools",
                  "name": "Python Tools Fallback",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "i18n": {
                    "baseName": "i18n/messages",
                    "locales": ["ja"]
                  },
                  "capabilities": [
                    "%s",
                    "%s",
                    "%s"
                  ]
                }
                """.formatted(
                                RuntimeMeshToolRegistry.REQUIRED_CAPABILITY,
                                RuntimeModelingToolRegistry.REQUIRED_CAPABILITY,
                                RuntimeAutoMeshAlgorithmRegistry.REQUIRED_CAPABILITY),
                StandardCharsets.UTF_8);

        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final PreviewPluginCandidate candidate;
        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final Map<String, PreviewPluginCandidate> discovered =
                    new KernelPluginDiscovery(plugins, log).discover(failures);
            assertTrue(failures.isEmpty(), () -> "Unexpected discovery failures: " + failures);
            candidate = discovered.get("dev.turboism.test.py-tools");
            assertNotNull(candidate);
            assertTrue(candidate.isPythonPlugin());

            final RuntimeScheduler scheduler = KernelRuntimeTestSupport.rejectedScheduler();
            final HostSession host = new HostSession(Optional::empty);
            try (SharedAsyncHostReadLane lane = new SharedAsyncHostReadLane(2);
                    DisposableScope scope = new DisposableScope();
                    URLClassLoader classLoader = new URLClassLoader(
                            new URL[] {candidate.jar().toUri().toURL()},
                            PythonPluginRuntimeParityTest.class.getClassLoader());
                    KernelPluginContextFactory factory = new KernelPluginContextFactory(
                            home,
                            scheduler,
                            host.adapterAccess(),
                            lane,
                            log,
                            new RuntimeFailureCollector(),
                            FileChooserHistoryService.unavailable(),
                            Locale.JAPANESE)) {
                final PluginContextBundle bundle = factory.create(candidate.descriptor(), classLoader, scope);
                final CorePluginContext context = bundle.context();

                assertInstanceOf(
                        RuntimeMeshToolRegistry.class,
                        context.services().find(MeshToolRegistry.class).orElseThrow());
                assertInstanceOf(
                        RuntimeModelingToolRegistry.class,
                        context.services().find(ModelingToolRegistry.class).orElseThrow());
                assertInstanceOf(
                        RuntimeAutoMeshAlgorithmRegistry.class,
                        context.services().find(AutoMeshAlgorithmRegistry.class).orElseThrow());

                assertTrue(bundle.localization().contains("greeting"));
                assertEquals("こんにちは", bundle.localization().text("greeting"));
                assertEquals("Pythonツール", bundle.localization().text("plugin.name"));
                assertEquals("こんにちは", context.localization().text("greeting"));
                assertFalse(bundle.localization().contains("missing.key"));
            } finally {
                host.close();
            }
        }
    }
}
