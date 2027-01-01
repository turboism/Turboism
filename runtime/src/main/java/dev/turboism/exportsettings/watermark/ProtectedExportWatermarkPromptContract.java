package dev.turboism.exportsettings.watermark;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * Public headless contract shared between {@code watermark}, {@code orchestration}, and
 * {@code dialog} for per-export watermark prompting and live preview rendering.
 */
public final class ProtectedExportWatermarkPromptContract {

    private ProtectedExportWatermarkPromptContract() {}

    /**
     * Returns the default visible texture-gutter watermark text template without exposing
     * package-private {@link ProtectedExportVisibleWatermark} internals outside the
     * {@code watermark} layer.
     *
     * @return default visible watermark text template
     */
    public static String defaultVisibleText() {
        return ProtectedExportVisibleWatermark.DEFAULT_TEXT;
    }

    /**
     * Input values provided to populate the per-export watermark prompt.
     *
     * @param exportedAt export timestamp
     * @param modelGuid model GUID
     * @param modelName model name
     * @param initialAuthor initial author text
     * @param initialRecipient initial recipient text
     * @param initialNote initial note text
     * @param initialTemplate initial payload template
     * @param watermarkSecret watermark secret salt
     * @param locale display locale
     * @param invisibleWatermarkEnabled whether invisible watermarking is enabled
     * @param visibleWatermarkEnabled whether visible watermarking is enabled
     * @param initialVisibleWatermarkText initial visible watermark text template
     */
    public record PromptRequest(
            Instant exportedAt,
            String modelGuid,
            String modelName,
            String initialAuthor,
            String initialRecipient,
            String initialNote,
            String initialTemplate,
            String watermarkSecret,
            Locale locale,
            boolean invisibleWatermarkEnabled,
            boolean visibleWatermarkEnabled,
            String initialVisibleWatermarkText) {

        /**
         * Normalizes null inputs so dialog rendering and preview stay safe.
         *
         * @param exportedAt export timestamp
         * @param modelGuid model GUID
         * @param modelName model name
         * @param initialAuthor initial author text
         * @param initialRecipient initial recipient text
         * @param initialNote initial note text
         * @param initialTemplate initial payload template
         * @param watermarkSecret watermark secret salt
         * @param locale display locale
         * @param invisibleWatermarkEnabled whether invisible watermarking is enabled
         * @param visibleWatermarkEnabled whether visible watermarking is enabled
         * @param initialVisibleWatermarkText initial visible watermark text template
         */
        public PromptRequest {
            exportedAt = exportedAt == null ? Instant.now() : exportedAt;
            modelGuid = modelGuid == null ? "" : modelGuid.strip();
            modelName = modelName == null ? "" : modelName.strip();
            initialAuthor = initialAuthor == null ? "" : initialAuthor.strip();
            initialRecipient = initialRecipient == null ? "" : initialRecipient.strip();
            initialNote = initialNote == null ? "" : initialNote.strip();
            initialTemplate = (initialTemplate == null || initialTemplate.isBlank())
                    ? ProtectedExportWatermarkTemplate.DEFAULT_TEMPLATE
                    : initialTemplate.strip();
            watermarkSecret = watermarkSecret == null ? "" : watermarkSecret.strip();
            locale = locale == null ? Locale.ENGLISH : locale;
            initialVisibleWatermarkText = (initialVisibleWatermarkText == null || initialVisibleWatermarkText.isBlank())
                    ? ProtectedExportVisibleWatermark.DEFAULT_TEXT
                    : initialVisibleWatermarkText.strip();
        }

        /**
         * Convenience constructor preserving the 9-parameter signature for invisible-watermark callers.
         *
         * @param exportedAt export timestamp
         * @param modelGuid model GUID
         * @param modelName model name
         * @param initialAuthor initial author text
         * @param initialRecipient initial recipient text
         * @param initialNote initial note text
         * @param initialTemplate initial payload template
         * @param watermarkSecret watermark secret salt
         * @param locale display locale
         */
        public PromptRequest(
                final Instant exportedAt,
                final String modelGuid,
                final String modelName,
                final String initialAuthor,
                final String initialRecipient,
                final String initialNote,
                final String initialTemplate,
                final String watermarkSecret,
                final Locale locale) {
            this(
                    exportedAt,
                    modelGuid,
                    modelName,
                    initialAuthor,
                    initialRecipient,
                    initialNote,
                    initialTemplate,
                    watermarkSecret,
                    locale,
                    true,
                    false,
                    ProtectedExportVisibleWatermark.DEFAULT_TEXT);
        }
    }

    /**
     * Confirmed per-export watermark field values returned to the orchestrator.
     *
     * @param author confirmed author text
     * @param recipient confirmed recipient text
     * @param note confirmed note text
     * @param payloadTemplate confirmed payload template
     * @param visibleWatermarkText confirmed visible watermark text template
     */
    public record WatermarkInput(
            String author, String recipient, String note, String payloadTemplate, String visibleWatermarkText) {

        /**
         * Normalizes confirmed text fields.
         *
         * @param author confirmed author text
         * @param recipient confirmed recipient text
         * @param note confirmed note text
         * @param payloadTemplate confirmed payload template
         * @param visibleWatermarkText confirmed visible watermark text template
         */
        public WatermarkInput {
            author = author == null ? "" : author.strip();
            recipient = recipient == null ? "" : recipient.strip();
            note = note == null ? "" : note.strip();
            payloadTemplate = payloadTemplate == null ? "" : payloadTemplate.strip();
            visibleWatermarkText = visibleWatermarkText == null ? "" : visibleWatermarkText.strip();
        }

        /**
         * Convenience constructor preserving the 4-parameter signature when visible text is unchanged.
         *
         * @param author confirmed author text
         * @param recipient confirmed recipient text
         * @param note confirmed note text
         * @param payloadTemplate confirmed payload template
         */
        public WatermarkInput(
                final String author, final String recipient, final String note, final String payloadTemplate) {
            this(author, recipient, note, payloadTemplate, "");
        }
    }

    /**
     * Rendered live preview for the watermark prompt dialog.
     *
     * @param resolvedPayload resolved invisible watermark payload text
     * @param tagHex 48-bit watermark tag hex string
     * @param resolvedVisibleText resolved visible texture-gutter watermark text
     */
    public record Preview(String resolvedPayload, String tagHex, String resolvedVisibleText) {
        /**
         * Validates that all preview fields are non-null.
         *
         * @param resolvedPayload resolved invisible watermark payload text
         * @param tagHex 48-bit watermark tag hex string
         * @param resolvedVisibleText resolved visible texture-gutter watermark text
         */
        public Preview {
            resolvedPayload = Objects.requireNonNull(resolvedPayload, "resolvedPayload");
            tagHex = Objects.requireNonNull(tagHex, "tagHex");
            resolvedVisibleText = Objects.requireNonNull(resolvedVisibleText, "resolvedVisibleText");
        }
    }

    /**
     * Renders a live preview of the resolved invisible payload, 48-bit tag, and visible texture
     * text for the dialog layer.
     *
     * @param request prompt request providing immutable export context and secret
     * @param author current author field text
     * @param recipient current recipient field text
     * @param note current note field text
     * @param template current payload template text
     * @param visibleText current visible watermark text template
     * @return rendered preview snapshot
     */
    public static Preview renderPreview(
            final PromptRequest request,
            final String author,
            final String recipient,
            final String note,
            final String template,
            final String visibleText) {
        Objects.requireNonNull(request, "request");
        final ProtectedExportWatermarkTemplate.Context context = new ProtectedExportWatermarkTemplate.Context(
                request.exportedAt(), request.modelGuid(), request.modelName(), author, recipient, note);
        final ProtectedExportWatermarkTemplate.ResolvedPayload resolved =
                ProtectedExportWatermarkTemplate.resolve(template, context);
        final String tagHex =
                ProtectedExportWatermark.computeTagHex(resolved.resolvedText(), request.watermarkSecret());
        final String visibleResolved = ProtectedExportWatermarkTemplate.expandPlaceholdersOnly(
                visibleText, context, ProtectedExportVisibleWatermark.DEFAULT_TEXT);
        return new Preview(resolved.resolvedText(), tagHex, visibleResolved);
    }
}
