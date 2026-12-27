package dev.turboism.sdk.cubism.template;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import java.util.List;
import java.util.Objects;

/**
 * Manages Cubism native Model Templates and applies them to the active modeling document.
 *
 * <p>Templates are addressed by logical identifier rather than filesystem paths. Local templates
 * live in Cubism's managed user template library; official templates are read-only. Mutating
 * template application joins an active
 * {@link dev.turboism.sdk.cubism.transaction.AuthoringTransactionService} transaction when one is
 * open on the calling thread, or runs in a standalone coordinator-managed Undo group otherwise.</p>
 */
@CubismEditor(from = "5.1.00")
public interface ModelTemplateService {

    /**
     * Lists local and official model templates available to the host.
     *
     * @return the list
     */
    TemplateCatalog list();

    /**
     * Exports the active modeling document into the local model template library.
     *
     * @param request the request
     * @return the resulting {@code TemplateEntry}
     */
    TemplateEntry create(CreateRequest request);

    /**
     * Imports a validated {@code .cmo3} model payload into the local model template library.
     *
     * @param request the request
     * @return the import template
     */
    TemplateEntry importTemplate(ImportRequest request);

    /**
     * Deletes a local model template by identifier; returns {@code false} if absent.
     *
     * @param templateId the template ID
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean delete(String templateId);

    /**
     * Loads a template and computes native ArtMesh auto-pairings against the active model.
     *
     * @param request the request
     * @return the preview
     */
    TemplatePreview preview(PreviewRequest request);

    /**
     * Applies a template to the active modeling document inside the active or standalone Undo group.
     *
     * @param request the request
     * @return the apply
     */
    ApplyResult apply(ApplyRequest request);

    /**
     * Returns a fail-closed sentinel when no native template provider is installed.
     *
     * @return the unavailable
     */
    static ModelTemplateService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Storage scope of a model template entry. */
    enum Scope {
        /** User-managed template stored in Cubism's local template library. */
        LOCAL,
        /** Read-only template shipped with Cubism Editor. */
        OFFICIAL
    }

    /** Strategy for resolving duplicate parameter, part, and deformer IDs during template merge. */
    enum IdMergeMode {
        /** Overwrites matching target IDs with template definitions. */
        OVERWRITE,
        /** Adds template entries alongside existing target IDs. */
        ADD
    }

    /** Strategy for resolving duplicate physics or motion-sync setting names during template merge. */
    enum NameMergeMode {
        /** Skips merging conflicting settings when a matching name already exists. */
        SKIP,
        /** Renames incoming template settings when a matching name already exists. */
        RENAME
    }

    /** Strategy for resolving label colors on merged template elements. */
    enum LabelColorMergeMode {
        /** Applies the explicitly specified label color from {@link LabelColorMergeSetting#specifiedColor()}. */
        USE_SPECIFIED,
        /** Preserves the label color defined in the template. */
        USE_TEMPLATE,
        /** Preserves the target model's original label color. */
        USE_ORIGINAL
    }

    /**
     * Label-color merge rule for one element family during template merge.
     *
     * @param mode merge strategy for the label color
     * @param specifiedColor color applied when {@code mode} is {@link LabelColorMergeMode#USE_SPECIFIED}
     */
    record LabelColorMergeSetting(LabelColorMergeMode mode, NativeLabelColor specifiedColor) {
        /**
         * Validates the merge mode and normalizes a {@code null} color to {@link NativeLabelColor.Default}.
         *
         * @param mode merge strategy for the label color
         * @param specifiedColor color applied when {@code mode} is {@link LabelColorMergeMode#USE_SPECIFIED}
         */
        public LabelColorMergeSetting {
            Objects.requireNonNull(mode, "mode");
            specifiedColor = specifiedColor == null ? new NativeLabelColor.Default() : specifiedColor;
        }
    }

    /**
     * Optional native merge controls beyond {@link IdMergeMode}.
     *
     * <p>Any {@code null} component preserves Cubism's host default for that merge setting.</p>
     *
     * @param physicsNameMergeMode duplicate physics setting name resolution mode, or {@code null} for host default
     * @param motionSyncNameMergeMode duplicate motion-sync setting name resolution mode, or {@code null} for host
     *     default
     * @param parameterGroupLabelColor parameter-group label-color rule, or {@code null} for host default
     * @param partLabelColor part label-color rule, or {@code null} for host default
     * @param deformerLabelColor deformer label-color rule, or {@code null} for host default
     * @param artMeshLabelColor ArtMesh label-color rule, or {@code null} for host default
     */
    record MergeOptions(
            NameMergeMode physicsNameMergeMode,
            NameMergeMode motionSyncNameMergeMode,
            LabelColorMergeSetting parameterGroupLabelColor,
            LabelColorMergeSetting partLabelColor,
            LabelColorMergeSetting deformerLabelColor,
            LabelColorMergeSetting artMeshLabelColor) {

        /**
         * Returns merge options that preserve every host default setting.
         *
         * @return default merge options
         */
        public static MergeOptions defaults() {
            return new MergeOptions(null, null, null, null, null, null);
        }
    }

    /**
     * Metadata describing one model template in the Cubism library.
     *
     * @param id the ID
     * @param name the name
     * @param scope the scope
     * @param author the author
     * @param description the description
     * @param hasThumbnail the has thumbnail
     * @param attachmentCount the attachment count
     */
    record TemplateEntry(
            String id,
            String name,
            Scope scope,
            String author,
            String description,
            boolean hasThumbnail,
            int attachmentCount) {
        /**
         * Creates a new {@code TemplateEntry} instance.
         *
         * @param id the ID
         * @param name the name
         * @param scope the scope
         * @param author the author
         * @param description the description
         * @param hasThumbnail the has thumbnail
         * @param attachmentCount the attachment count
         */
        public TemplateEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(scope, "scope");
            author = author == null ? "" : author;
            description = description == null ? "" : description;
            if (attachmentCount < 0) {
                throw new IllegalArgumentException("attachmentCount must not be negative");
            }
        }
    }

    /**
     * Snapshot of available templates and host availability.
     *
     * @param available the available
     * @param templates the templates
     */
    record TemplateCatalog(boolean available, List<TemplateEntry> templates) {
        /**
         * Creates a new {@code TemplateCatalog} instance.
         *
         * @param available the available
         * @param templates the templates
         */
        public TemplateCatalog {
            templates = templates == null ? List.of() : List.copyOf(templates);
        }
    }

    /**
     * Request to export the active modeling document as a local model template.
     *
     * @param name the name
     * @param author the author
     * @param description the description
     * @param overwrite the overwrite
     */
    record CreateRequest(String name, String author, String description, boolean overwrite) {
        /**
         * Creates a new {@code CreateRequest} instance.
         *
         * @param name the name
         * @param author the author
         * @param description the description
         * @param overwrite the overwrite
         */
        public CreateRequest {
            Objects.requireNonNull(name, "name");
            author = author == null ? "" : author;
            description = description == null ? "" : description;
        }
    }

    /**
     * Request to import a {@code .cmo3} payload into the local model template library.
     *
     * @param name the name
     * @param author the author
     * @param description the description
     * @param cmo3Bytes the cmo 3 bytes
     * @param thumbnailPngBytes the thumbnail PNG bytes
     * @param overwrite the overwrite
     */
    record ImportRequest(
            String name,
            String author,
            String description,
            byte[] cmo3Bytes,
            byte[] thumbnailPngBytes,
            boolean overwrite) {
        /**
         * Creates a new {@code ImportRequest} instance.
         *
         * @param name the name
         * @param author the author
         * @param description the description
         * @param cmo3Bytes the cmo 3 bytes
         * @param thumbnailPngBytes the thumbnail PNG bytes
         * @param overwrite the overwrite
         */
        public ImportRequest {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(cmo3Bytes, "cmo3Bytes");
            author = author == null ? "" : author;
            description = description == null ? "" : description;
            cmo3Bytes = cmo3Bytes.clone();
            thumbnailPngBytes = thumbnailPngBytes == null ? null : thumbnailPngBytes.clone();
        }

        /**
         * Returns a defensive copy of the CMO3 bytes.
         *
         * @return the CMO3 byte array
         */
        @Override
        public byte[] cmo3Bytes() {
            return cmo3Bytes.clone();
        }

        /**
         * Returns a defensive copy of the thumbnail PNG bytes.
         *
         * @return the thumbnail PNG byte array
         */
        @Override
        public byte[] thumbnailPngBytes() {
            return thumbnailPngBytes == null ? null : thumbnailPngBytes.clone();
        }
    }

    /**
     * Pairing between one template ArtMesh ID and one target model ArtMesh ID.
     *
     * @param templateArtMeshId the template art mesh ID
     * @param targetArtMeshId the target art mesh ID
     */
    record ArtMeshMapping(String templateArtMeshId, String targetArtMeshId) {
        /**
         * Creates a new {@code ArtMeshMapping} instance.
         *
         * @param templateArtMeshId the template art mesh ID
         * @param targetArtMeshId the target art mesh ID
         */
        public ArtMeshMapping {
            Objects.requireNonNull(templateArtMeshId, "templateArtMeshId");
            Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        }
    }

    /**
     * Request to inspect a template and preview native ArtMesh auto-pairings.
     *
     * @param templateId the template ID
     * @param targetArtMeshIds the target art mesh IDs
     */
    record PreviewRequest(String templateId, List<String> targetArtMeshIds) {
        /**
         * Creates a new {@code PreviewRequest} instance.
         *
         * @param templateId the template ID
         * @param targetArtMeshIds the target art mesh IDs
         */
        public PreviewRequest {
            Objects.requireNonNull(templateId, "templateId");
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
        }
    }

    /**
     * Read-only template structure and native auto-pairing preview against the active model.
     *
     * @param available the available
     * @param templateId the template ID
     * @param templateArtMeshIds the template art mesh IDs
     * @param targetArtMeshIds the target art mesh IDs
     * @param autoMappings the auto mappings
     * @param templateDeformerIds the template deformer IDs
     * @param templateParameterIds the template parameter IDs
     */
    record TemplatePreview(
            boolean available,
            String templateId,
            List<String> templateArtMeshIds,
            List<String> targetArtMeshIds,
            List<ArtMeshMapping> autoMappings,
            List<String> templateDeformerIds,
            List<String> templateParameterIds) {
        /**
         * Creates a new {@code TemplatePreview} instance.
         *
         * @param available the available
         * @param templateId the template ID
         * @param templateArtMeshIds the template art mesh IDs
         * @param targetArtMeshIds the target art mesh IDs
         * @param autoMappings the auto mappings
         * @param templateDeformerIds the template deformer IDs
         * @param templateParameterIds the template parameter IDs
         */
        public TemplatePreview {
            templateId = templateId == null ? "" : templateId;
            templateArtMeshIds = templateArtMeshIds == null ? List.of() : List.copyOf(templateArtMeshIds);
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
            autoMappings = autoMappings == null ? List.of() : List.copyOf(autoMappings);
            templateDeformerIds = templateDeformerIds == null ? List.of() : List.copyOf(templateDeformerIds);
            templateParameterIds = templateParameterIds == null ? List.of() : List.copyOf(templateParameterIds);
        }
    }

    /**
     * Request to apply a model template to the active modeling document.
     *
     * @param templateId the template ID
     * @param targetArtMeshIds the target art mesh IDs
     * @param artMeshMappings the art mesh mappings
     * @param replaceAutoMappings the replace auto mappings
     * @param idMergeMode the ID merge mode
     * @param mergeOptions the merge options
     */
    record ApplyRequest(
            String templateId,
            List<String> targetArtMeshIds,
            List<ArtMeshMapping> artMeshMappings,
            boolean replaceAutoMappings,
            IdMergeMode idMergeMode,
            MergeOptions mergeOptions) {
        /**
         * Canonical constructor normalizing optional collections and defaulting null merge options.
         *
         * @param templateId logical template identifier
         * @param targetArtMeshIds optional subset of target model ArtMesh IDs
         * @param artMeshMappings explicit template-to-target ArtMesh pairings
         * @param replaceAutoMappings whether to clear native auto-pairings before applying explicit pairings
         * @param idMergeMode duplicate ID resolution mode
         * @param mergeOptions optional native merge controls
         */
        public ApplyRequest {
            Objects.requireNonNull(templateId, "templateId");
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
            artMeshMappings = artMeshMappings == null ? List.of() : List.copyOf(artMeshMappings);
            idMergeMode = idMergeMode == null ? IdMergeMode.OVERWRITE : idMergeMode;
            mergeOptions = mergeOptions == null ? MergeOptions.defaults() : mergeOptions;
        }

        /**
         * Backward-compatible constructor using host-default {@link MergeOptions}.
         *
         * @param templateId logical template identifier
         * @param targetArtMeshIds optional subset of target model ArtMesh IDs
         * @param artMeshMappings explicit template-to-target ArtMesh pairings
         * @param replaceAutoMappings whether to clear native auto-pairings before applying explicit pairings
         * @param idMergeMode duplicate ID resolution mode
         */
        public ApplyRequest(
                final String templateId,
                final List<String> targetArtMeshIds,
                final List<ArtMeshMapping> artMeshMappings,
                final boolean replaceAutoMappings,
                final IdMergeMode idMergeMode) {
            this(
                    templateId,
                    targetArtMeshIds,
                    artMeshMappings,
                    replaceAutoMappings,
                    idMergeMode,
                    MergeOptions.defaults());
        }
    }

    /**
     * Outcome of applying a model template to the active modeling document.
     *
     * @param templateId the template ID
     * @param idMergeMode the ID merge mode
     * @param appliedMappings the applied mappings
     * @param addedDeformerIds the added deformer IDs
     * @param addedParameterIds the added parameter IDs
     * @param totalDeformerCount the total deformer count
     * @param totalParameterCount the total parameter count
     */
    record ApplyResult(
            String templateId,
            IdMergeMode idMergeMode,
            List<ArtMeshMapping> appliedMappings,
            List<String> addedDeformerIds,
            List<String> addedParameterIds,
            int totalDeformerCount,
            int totalParameterCount) {
        /**
         * Creates a new {@code ApplyResult} instance.
         *
         * @param templateId the template ID
         * @param idMergeMode the ID merge mode
         * @param appliedMappings the applied mappings
         * @param addedDeformerIds the added deformer IDs
         * @param addedParameterIds the added parameter IDs
         * @param totalDeformerCount the total deformer count
         * @param totalParameterCount the total parameter count
         */
        public ApplyResult {
            Objects.requireNonNull(templateId, "templateId");
            Objects.requireNonNull(idMergeMode, "idMergeMode");
            appliedMappings = appliedMappings == null ? List.of() : List.copyOf(appliedMappings);
            addedDeformerIds = addedDeformerIds == null ? List.of() : List.copyOf(addedDeformerIds);
            addedParameterIds = addedParameterIds == null ? List.of() : List.copyOf(addedParameterIds);
        }
    }

    /** Fail-closed sentinel returned when no native template provider is available. */
    enum Unavailable implements ModelTemplateService {
        /** Instance option. */
        INSTANCE;

        @Override
        public TemplateCatalog list() {
            return new TemplateCatalog(false, List.of());
        }

        @Override
        public TemplateEntry create(final CreateRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TemplateEntry importTemplate(final ImportRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean delete(final String templateId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TemplatePreview preview(final PreviewRequest request) {
            final String id = request == null ? "" : request.templateId();
            return new TemplatePreview(false, id, List.of(), List.of(), List.of(), List.of(), List.of());
        }

        @Override
        public ApplyResult apply(final ApplyRequest request) {
            throw new UnsupportedOperationException();
        }
    }
}
