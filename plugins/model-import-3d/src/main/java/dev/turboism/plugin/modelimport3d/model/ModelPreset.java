package dev.turboism.plugin.modelimport3d.model;

import java.io.IOException;

/** Small, self-contained GLB primitives bundled with the plugin. */
public enum ModelPreset {
    /** Cube option. */
    CUBE("cube", "Cube"),
    /** Tetrahedron option. */
    TETRAHEDRON("tetrahedron", "Regular tetrahedron (triangular pyramid)"),
    /** Triangle option. */
    TRIANGLE("triangle", "Triangle"),
    /** Cylinder option. */
    CYLINDER("cylinder", "Cylinder"),
    /** Sphere option. */
    SPHERE("sphere", "Sphere"),
    /** Square option. */
    SQUARE("square", "Square"),
    /** Circle option. */
    CIRCLE("circle", "Circle"),
    /** Inward ring option. */
    INWARD_RING("inward-ring", "Ring (flat, double-sided)"),
    /** Annulus option. */
    ANNULUS("annulus", "Ring (flat)"),
    /** Torus option. */
    TORUS("torus", "Donut (solid)");

    private static final int MAX_PRESET_BYTES = 256 * 1024;

    private final String id;
    private final String label;

    ModelPreset(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /**
     * Returns or handles id.
     *
     * @return the id result
     */
    public String id() {
        return id;
    }

    /**
     * Returns or handles label key.
     *
     * @return the label key result
     */
    public String labelKey() {
        return "preset." + id;
    }

    /**
     * Returns or handles fallback label.
     *
     * @return the fallback label result
     */
    public String fallbackLabel() {
        return label;
    }

    /**
     * Returns or handles read.
     *
     * @return the read result
     * @throws IOException if the bundled preset cannot be read or exceeds the size limit
     */
    public byte[] read() throws IOException {
        String resource = "/META-INF/turboism/model-import-3d/presets/" + id + ".glb";
        try (var stream = ModelPreset.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing bundled preset: " + id);
            byte[] bytes = stream.readNBytes(MAX_PRESET_BYTES + 1);
            if (bytes.length > MAX_PRESET_BYTES) throw new IOException("Bundled preset exceeds size limit: " + id);
            return bytes;
        }
    }
}
