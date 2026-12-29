package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.common.McpGuideResources;
import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpHelpCatalog;
import dev.turboism.plugin.mcp.support.McpHelpSnapshotCodec;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Deterministic generator for {@code src/main/resources/META-INF/turboism/mcp/help-catalog.json}.
 *
 * <p>Assembles the live headless production MCP tool surface via {@link McpServerLauncher} and
 * writes the canonical UTF-8 JSON snapshot using {@link McpHelpSnapshotCodec}.
 */
public final class McpHelpCatalogGenerator {

    private McpHelpCatalogGenerator() {}

    /**
     * Generates {@code help-catalog.json} at the path provided in {@code args[0]}.
     *
     * @param args single-element array containing the target output file path
     * @throws IOException if creating parent directories or writing the snapshot fails
     */
    public static void main(final String[] args) throws IOException {
        if (args == null || args.length != 1 || args[0] == null || args[0].isBlank()) {
            throw new IllegalArgumentException("Expected exactly one argument: <output-help-catalog.json>");
        }
        final Path outputPath = Path.of(args[0]).toAbsolutePath().normalize();
        final Path tempStateDir = Files.createTempDirectory("turboism-mcp-help-gen-");
        try {
            final McpHelpCatalog catalog = buildLiveHelpCatalog(tempStateDir);
            final String encoded = McpHelpSnapshotCodec.encode(catalog);
            final Path parent = outputPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (Files.isRegularFile(outputPath)) {
                final String existing = Files.readString(outputPath, StandardCharsets.UTF_8);
                if (existing.equals(encoded)) {
                    return;
                }
            }
            Files.writeString(outputPath, encoded, StandardCharsets.UTF_8);
        } finally {
            deleteRecursively(tempStateDir);
        }
    }

    static McpHelpCatalog buildLiveHelpCatalog(final Path stateDir) {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                reads.cubism,
                reads.cubism.history(),
                WorkspaceService.unavailable(),
                WorkspaceLayoutService.unavailable(),
                McpServerLauncher.Dependencies.emptyDiagnostics(),
                EditorCommandService.unavailable(),
                new FakeDirectUiScheduler(),
                stateDir,
                0,
                120,
                false);
        final McpToolCatalog tools = McpServerLauncher.productionToolCatalog(deps);
        final McpProtocol protocol =
                McpProtocol.forCatalogs(tools, McpGuideResources.catalog(), McpPromptCatalog.defaults());
        return protocol.helpCatalog();
    }

    private static void deleteRecursively(final Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            final var paths = walk.sorted(java.util.Comparator.reverseOrder()).toList();
            for (final Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }
}
