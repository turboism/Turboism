package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Target Live2D Cubism SDK compatibility profile selectable in the ACP chat window.
 */
public enum AcpTargetSdk {
    /** Enum constant representing auto. */
    AUTO(
            "auto",
            "Auto (Model)",
            "composer.target-sdk.auto",
            null,
            "Match the active Cubism model's configured Target SDK version. Inspect capabilities before using version-gated features."),
    /** Enum constant representing latest no sdk. */
    LATEST_NO_SDK(
            "latest_no_sdk",
            "Latest (No SDK)",
            "composer.target-sdk.latest-no-sdk",
            ModelTargetVersion.LATEST_NO_SDK,
            "Target Latest Cubism (No SDK / Video). All Cubism Editor features including Blend Shapes, Extended Interpolation, ArtPath, Multiply/Screen colors, Inverted Masks, Glue, and Skinning are allowed; SDK export constraints do not apply."),
    /** Enum constant representing sdk 5 3. */
    SDK_5_3(
            "sdk_5_3",
            "SDK 5.3",
            null,
            ModelTargetVersion.CUBISM_5_3,
            "Target Live2D Cubism SDK 5.3 / Cubism 5.3. Blend Shapes, Extended Interpolation, Multiply/Screen colors, Inverted Masks, Glue, Skinning, and Cubism 5.x features are allowed."),
    /** Enum constant representing sdk 5 0. */
    SDK_5_0(
            "sdk_5_0",
            "SDK 5.0",
            null,
            ModelTargetVersion.CUBISM_5_0,
            "Target Live2D Cubism SDK 5.0 / Cubism 5.0. Blend Shapes, Multiply/Screen colors, Inverted Masks, Glue, and Skinning are allowed; avoid Cubism 5.3-only extensions."),
    /** Enum constant representing sdk 4 2. */
    SDK_4_2(
            "sdk_4_2",
            "SDK 4.2",
            null,
            ModelTargetVersion.CUBISM_4_2,
            "Target Live2D Cubism SDK 4.2 / Cubism 4.2. Multiply/Screen colors, Inverted Masks, Glue, and Skinning are allowed; do NOT use Cubism 5.0+ Blend Shapes or 5.x-only features."),
    /** Enum constant representing sdk 4 0. */
    SDK_4_0(
            "sdk_4_0",
            "SDK 4.0",
            null,
            ModelTargetVersion.CUBISM_4_0,
            "Target Live2D Cubism SDK 4.0 / Cubism 4.0. Inverted Masks, Glue, and Skinning are allowed; do NOT use SDK 4.2+ Multiply/Screen colors or 5.0+ Blend Shapes."),
    /** Enum constant representing sdk 3 3. */
    SDK_3_3(
            "sdk_3_3",
            "SDK 3.3",
            null,
            ModelTargetVersion.CUBISM_3_3,
            "Target Live2D Cubism SDK 3.3 / Cubism 3.3. Do NOT use SDK 4.0+ Inverted Masks, SDK 4.2+ Multiply/Screen colors, or SDK 5.0+ Blend Shapes."),
    /** Enum constant representing sdk 3 0. */
    SDK_3_0(
            "sdk_3_0",
            "SDK 3.0",
            null,
            ModelTargetVersion.CUBISM_3_0,
            "Target Live2D Cubism SDK 3.0 / Cubism 3.0 (3.2). Do NOT use SDK 3.3+ Bezier/Quad warp transforms, SDK 4.0+ Inverted Masks, SDK 4.2+ Multiply/Screen colors, or SDK 5.0+ Blend Shapes.");

    private final String id;
    private final String label;
    private final String labelKey;
    private final ModelTargetVersion modelTargetVersion;
    private final String promptGuidance;

    AcpTargetSdk(
            final String id,
            final String label,
            final String labelKey,
            final ModelTargetVersion modelTargetVersion,
            final String promptGuidance) {
        this.id = id;
        this.label = label;
        this.labelKey = labelKey;
        this.modelTargetVersion = modelTargetVersion;
        this.promptGuidance = promptGuidance;
    }

    String id() {
        return id;
    }

    /**
     * Handles label.
     *
     * @return the result
     */
    public String label() {
        return label;
    }

    /**
     * Handles label key.
     *
     * @return the result
     */
    public Optional<String> labelKey() {
        return Optional.ofNullable(labelKey);
    }

    /**
     * Handles to model target version.
     *
     * @return the result
     */
    public Optional<ModelTargetVersion> toModelTargetVersion() {
        return Optional.ofNullable(modelTargetVersion);
    }

    /**
     * Handles prompt guidance.
     *
     * @return the result
     */
    public String promptGuidance() {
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

    /**
     * Handles from model target version.
     *
     * @param version the version
     * @return the result
     */
    public static AcpTargetSdk fromModelTargetVersion(final ModelTargetVersion version) {
        Objects.requireNonNull(version, "version");
        for (AcpTargetSdk candidate : values()) {
            if (candidate.modelTargetVersion == version) {
                return candidate;
            }
        }
        return AUTO;
    }

    /**
     * Maps host-supported Cubism target versions into ACP choices ordered newest to oldest.
     *
     * @param supported the supported
     * @return the result
     */
    public static List<AcpTargetSdk> fromSupportedVersions(final List<ModelTargetVersion> supported) {
        if (supported == null || supported.isEmpty()) {
            return List.of();
        }
        final Set<ModelTargetVersion> allowed = Set.copyOf(supported);
        final ArrayList<AcpTargetSdk> ordered = new ArrayList<>();
        for (AcpTargetSdk candidate : values()) {
            if (candidate.modelTargetVersion != null && allowed.contains(candidate.modelTargetVersion)) {
                ordered.add(candidate);
            }
        }
        return List.copyOf(ordered);
    }
}
