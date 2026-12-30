package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Package-private {@link McpTransactionDomain.ToolSource} backed by an {@link McpToolCatalog}. */
final class McpTransactionCatalogToolSource implements McpTransactionDomain.ToolSource {
    private final McpToolCatalog catalog;

    McpTransactionCatalogToolSource(final McpToolCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    @Override
    // Registered MCP tool descriptor schema maps always have String keys.
    @SuppressWarnings("unchecked")
    public Optional<McpTransactionDomain.ToolDescriptor> descriptor(final String name) {
        final McpRegisteredTool registration;
        try {
            registration = catalog.registration(name);
        } catch (IllegalArgumentException unknownTool) {
            return Optional.empty();
        }
        return Optional.of(new McpTransactionDomain.ToolDescriptor(
                registration.effect(),
                registration.transactionEligible(),
                registration.versionSupport(),
                (Map<String, Object>) registration.publicDefinition().get("inputSchema"),
                (Map<String, Object>) registration.publicDefinition().get("outputSchema")));
    }

    @Override
    public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
        return catalog.callRaw(name, arguments);
    }
}
