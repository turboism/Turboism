package dev.turboism.plugin.acp;

import java.util.Locale;

/**
 * Target Live2D Cubism SDK compatibility profile selectable in the ACP chat window.
 */
enum AcpTargetSdk {
    AUTO(
            "auto",
            "Auto (Model)",
            "Match the active Cubism model's configured Target SDK version. Inspect capabilities before using version-gated features."),
    SDK_5_3(
            "sdk_5_3",
            "SDK 5.3",
            "Target Live2D Cubism SDK 5.3 / Cubism 5.3. Blend Shapes, Extended Interpolation, Multiply/Screen colors, Inverted Masks, Glue, Skinning, and Cubism 5.x features are allowed."),
    SDK_5_0(
            "sdk_5_0",
            "SDK 5.0",
            "Target Live2D Cubism SDK 5.0 / Cubism 5.0. Blend Shapes, Multiply/Screen colors, Inverted Masks, Glue, and Skinning are allowed; avoid Cubism 5.3-only extensions."),
    SDK_4_2(
            "sdk_4_2",
            "SDK 4.2",
            "Target Live2D Cubism SDK 4.2 / Cubism 4.2. Multiply/Screen colors, Inverted Masks, Glue, and Skinning are allowed; do NOT use Cubism 5.0+ Blend Shapes or 5.x-only features."),
    SDK_4_0(
            "sdk_4_0",
            "SDK 4.0",
            "Target Live2D Cubism SDK 4.0 / Cubism 4.0. Inverted Masks, Glue, and Skinning are allowed; do NOT use SDK 4.2+ Multiply/Screen colors or 5.0+ Blend Shapes."),
    SDK_3_3(
            "sdk_3_3",
            "SDK 3.3",
            "Target Live2D Cubism SDK 3.3 / Cubism 3.3. Do NOT use SDK 4.0+ Inverted Masks, SDK 4.2+ Multiply/Screen colors, or SDK 5.0+ Blend Shapes.");

    private final String id;
    private final String label;
    private final String promptGuidance;

    AcpTargetSdk(final String id, final String label, final String promptGuidance) {
        this.id = id;
        this.label = label;
        this.promptGuidance = promptGuidance;
    }

    String id() {
        return id;
    }

    String label() {
        return label;
    }

    String promptGuidance() {
        return promptGuidance;
    }

    static AcpTargetSdk fromId(final String raw) {
        if (raw == null || raw.isBlank()) {
            return AUTO;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        for (AcpTargetSdk value : values()) {
            if (value.id.equals(normalized)) {
                return value;
            }
        }
        return AUTO;
    }
}
