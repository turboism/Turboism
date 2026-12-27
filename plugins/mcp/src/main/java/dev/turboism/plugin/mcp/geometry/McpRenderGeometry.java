package dev.turboism.plugin.mcp.geometry;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Pure render-geometry value types and state validation shared by geometry evaluators and render domain. */
public final class McpRenderGeometry {

    /** Maximum encoded PNG payload size for MCP render outputs. */
    public static final int MAX_PNG_BYTES = 3 * 1024 * 1024;

    private McpRenderGeometry() {}

    /** Pixel-space crop rectangle within a full rendered frame. */
    public record Crop(int x, int y, int width, int height) {
        /**
         * Returns a JSON-ready metadata map describing this crop rectangle.
         *
         * @return map containing x, y, width, and height
         */
        public Map<String, Object> metadata() {
            return Map.of("x", x, "y", y, "width", width, "height", height);
        }
    }

    /** Captured model, render state, and parameter metadata snapshot for render/pose evaluation. */
    public record RenderContext(CubismModel model, Map<String, Object> state, List<Map<String, Object>> parameters) {}

    /** Supplies the current active model render context. */
    @FunctionalInterface
    public interface RenderContextSource {
        /**
         * Reads the current render context on the calling thread.
         *
         * @return current render context snapshot
         */
        RenderContext context();
    }

    /**
     * Validates that {@code value} matches the discovered render state {@code actual}.
     *
     * @param value expected render state from client arguments
     * @param actual currently discovered render state
     */
    public static void requireExpected(final Object value, final Map<String, Object> actual) {
        if (!(value instanceof Map<?, ?> expected) || !expected.keySet().equals(actual.keySet())) {
            throw new IllegalArgumentException("expectedState must contain the complete discovered render state");
        }
        for (String key : actual.keySet()) {
            final Object current = actual.get(key);
            final Object previous = expected.get(key);
            final boolean same = current instanceof Number number && previous instanceof Number prior
                    ? new BigDecimal(number.toString()).compareTo(new BigDecimal(prior.toString())) == 0
                    : Objects.equals(current, previous);
            if (!same) {
                throw new McpDomainSupport.Stale(
                        "Render state changed; read turboism.render.state before retrying");
            }
        }
    }
}
