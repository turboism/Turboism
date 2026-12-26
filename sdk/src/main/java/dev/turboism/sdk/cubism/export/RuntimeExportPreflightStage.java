package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Locale;
import java.util.Objects;

/**
 * Canonical execution stages of {@link RuntimeExportPreflightEngine} in deterministic order.
 */
@CubismEditor
public enum RuntimeExportPreflightStage {
    /** Binary MOC3 structural, runtime-ID, binding, and target-format compatibility checks. */
    MOC3("moc3"),
    /** Texture atlas presence, dimension, and pixel-budget checks. */
    TEXTURES("textures"),
    /** Cubism Motion3 ({@code .motion3.json}) curve expressibility and reference checks. */
    MOTION3("motion3"),
    /** Cubism Expression3 ({@code .exp3.json}) parameter reference and blend-mode checks. */
    EXP3("exp3"),
    /** Cubism Pose3 ({@code .pose3.json}) part group and link reference checks. */
    POSE3("pose3"),
    /** Cubism UserData3 ({@code .userdata3.json}) target reference and motion event checks. */
    USERDATA3("userdata3"),
    /** Cubism Fade ({@code .fade.json}) timing and parameter reference checks. */
    FADE("fade"),
    /** Cubism Display Info ({@code .cdi3.json}) group reference and host-version checks. */
    CDI3("cdi3"),
    /** Cubism Model3 ({@code .model3.json}) hit-area, effect-group, and attachment checks. */
    MODEL3("model3"),
    /** Cubism Physics3 ({@code .physics3.json}) parameter binding and simulator checks. */
    PHYSICS3("physics3");

    private final String id;

    RuntimeExportPreflightStage(final String id) {
        this.id = id;
    }

    /**
     * Returns the stable lowercase wire identifier for this stage (e.g. {@code "moc3"}).
     *
     * @return the lowercase stage identifier
     */
    public String id() {
        return id;
    }

    /**
     * Resolves a stage by its wire identifier or enum constant name (case-insensitive).
     *
     * @param value stage identifier or enum name
     * @return matching stage
     * @throws IllegalArgumentException when {@code value} does not match any stage
     */
    public static RuntimeExportPreflightStage fromId(final String value) {
        Objects.requireNonNull(value, "value");
        final String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (final RuntimeExportPreflightStage stage : values()) {
            if (stage.id.equals(normalized)
                    || stage.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return stage;
            }
        }
        throw new IllegalArgumentException("Unknown runtime export preflight stage: " + value);
    }
}
