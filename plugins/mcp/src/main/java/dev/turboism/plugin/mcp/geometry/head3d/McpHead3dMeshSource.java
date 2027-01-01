package dev.turboism.plugin.mcp.geometry.head3d;

import java.util.Map;

/** Resolves a 3D head reference mesh for a given MCP session and raw headReference argument block. */
@FunctionalInterface
public interface McpHead3dMeshSource {

    /**
     * Resolves a preset or session-loaded 3D head mesh.
     *
     * @param sessionId active MCP session id
     * @param raw raw {@code headReference} argument map
     * @return resolved 3D head mesh
     */
    McpHead3dMesh resolve(String sessionId, Map<?, ?> raw);
}
