package dev.turboism.exportsettings.orchestration;

/**
 * Read/override view of a protected-export hardening policy used by orchestration coordinators
 * without creating a dependency cycle back to {@code dev.turboism.exportsettings}.
 */
public interface OrchestrationHardeningPolicy {

    /**
     * Returns whether strict deformer flattening mode is active.
     *
     * @return {@code true} when extended interpolation must be rejected at preflight
     */
    boolean isStrictFlatten();

    /**
     * Returns whether hybrid deformer obfuscation mode is active.
     *
     * @return {@code true} when over-budget or extended-interpolation deformers may be retained
     */
    boolean isHybridObfuscate();

    /**
     * Returns the maximum keyform budget per mesh in hybrid deformer flattening mode.
     *
     * @return positive keyform budget
     */
    int maxKeyformsPerMesh();

    /**
     * Returns whether invisible forensic watermarking is enabled.
     *
     * @return {@code true} when invisible watermarking is enabled
     */
    boolean watermarkEnabled();

    /**
     * Returns whether visible texture-gutter watermarking is enabled.
     *
     * @return {@code true} when visible watermarking is enabled
     */
    boolean visibleWatermarkEnabled();

    /**
     * Returns whether a per-export watermark metadata prompt should be shown.
     *
     * @return {@code true} when prompting is enabled
     */
    boolean watermarkPromptOnExport();

    /**
     * Returns the default watermark author string.
     *
     * @return watermark author value
     */
    String watermarkAuthor();

    /**
     * Returns the default watermark recipient string.
     *
     * @return watermark recipient value
     */
    String watermarkRecipient();

    /**
     * Returns the default watermark note string.
     *
     * @return watermark note value
     */
    String watermarkNote();

    /**
     * Returns the watermark payload template.
     *
     * @return watermark payload template
     */
    String watermarkPayload();

    /**
     * Returns the creator-owned watermark secret salt.
     *
     * @return watermark secret salt
     */
    String watermarkSecret();

    /**
     * Returns the visible texture-gutter watermark text template.
     *
     * @return visible watermark text template
     */
    String visibleWatermarkText();

    /**
     * Returns a copy of this policy with session-scoped watermark overrides applied.
     *
     * @param author overridden author string
     * @param recipient overridden recipient string
     * @param note overridden note string
     * @param payloadTemplate overridden payload template
     * @param visibleWatermarkText overridden visible watermark text template
     * @return policy instance with overrides applied
     */
    OrchestrationHardeningPolicy withWatermarkOverride(
            String author, String recipient, String note, String payloadTemplate, String visibleWatermarkText);
}
