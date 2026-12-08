package dev.turboism.sdk.cubism.template;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Manages Cubism native Model Templates and applies them to the active modeling document.
 *
 * <p>Templates are addressed by logical identifier rather than filesystem paths. Local templates
 * live in Cubism's managed user template library; official templates are read-only. Mutating
 * operations on the active model run inside a single standalone Editor Undo group without modal
 * dialogs.
 */
@CubismEditor
public interface ModelTemplateService {

    /** Lists local and official model templates available to the host. */
    TemplateCatalog list();

    /** Exports the active modeling document into the local model template library. */
    TemplateEntry create(CreateRequest request);

    /** Imports a validated {@code .cmo3} model payload into the local model template library. */
    TemplateEntry importTemplate(ImportRequest request);

    /** Deletes a local model template by identifier; returns {@code false} if absent. */
    boolean delete(String templateId);

    /** Loads a template and computes native ArtMesh auto-pairings against the active model. */
    TemplatePreview preview(PreviewRequest request);

    /** Applies a template to the active modeling document inside one standalone Editor Undo group. */
    ApplyResult apply(ApplyRequest request);

    /** Returns a fail-closed sentinel when no native template provider is installed. */
    static ModelTemplateService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Storage scope of a model template entry. */
    enum Scope {
        LOCAL,
        OFFICIAL
    }

    /** Strategy for resolving duplicate parameter, part, and deformer IDs during template merge. */
    enum IdMergeMode {
        OVERWRITE,
        ADD
    }

    /** Metadata describing one model template in the Cubism library. */
    record TemplateEntry(
            String id,
            String name,
            Scope scope,
            String author,
            String description,
            boolean hasThumbnail,
            int attachmentCount) {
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

    /** Snapshot of available templates and host availability. */
    record TemplateCatalog(boolean available, List<TemplateEntry> templates) {
        public TemplateCatalog {
            templates = templates == null ? List.of() : List.copyOf(templates);
        }
    }

    /** Request to export the active modeling document as a local model template. */
    record CreateRequest(String name, String author, String description, boolean overwrite) {
        public CreateRequest {
            Objects.requireNonNull(name, "name");
            author = author == null ? "" : author;
            description = description == null ? "" : description;
        }
    }

    /** Request to import a {@code .cmo3} payload into the local model template library. */
    record ImportRequest(
            String name,
            String author,
            String description,
            byte[] cmo3Bytes,
            byte[] thumbnailPngBytes,
            boolean overwrite) {
        public ImportRequest {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(cmo3Bytes, "cmo3Bytes");
            author = author == null ? "" : author;
            description = description == null ? "" : description;
            cmo3Bytes = cmo3Bytes.clone();
            thumbnailPngBytes = thumbnailPngBytes == null ? null : thumbnailPngBytes.clone();
        }

        @Override
        public byte[] cmo3Bytes() {
            return cmo3Bytes.clone();
        }

        @Override
        public byte[] thumbnailPngBytes() {
            return thumbnailPngBytes == null ? null : thumbnailPngBytes.clone();
        }
    }

    /** Pairing between one template ArtMesh ID and one target model ArtMesh ID. */
    record ArtMeshMapping(String templateArtMeshId, String targetArtMeshId) {
        public ArtMeshMapping {
            Objects.requireNonNull(templateArtMeshId, "templateArtMeshId");
            Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        }
    }

    /** Request to inspect a template and preview native ArtMesh auto-pairings. */
    record PreviewRequest(String templateId, List<String> targetArtMeshIds) {
        public PreviewRequest {
            Objects.requireNonNull(templateId, "templateId");
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
        }
    }

    /** Read-only template structure and native auto-pairing preview against the active model. */
    record TemplatePreview(
            boolean available,
            String templateId,
            List<String> templateArtMeshIds,
            List<String> targetArtMeshIds,
            List<ArtMeshMapping> autoMappings,
            List<String> templateDeformerIds,
            List<String> templateParameterIds) {
        public TemplatePreview {
            templateId = templateId == null ? "" : templateId;
            templateArtMeshIds = templateArtMeshIds == null ? List.of() : List.copyOf(templateArtMeshIds);
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
            autoMappings = autoMappings == null ? List.of() : List.copyOf(autoMappings);
            templateDeformerIds = templateDeformerIds == null ? List.of() : List.copyOf(templateDeformerIds);
            templateParameterIds = templateParameterIds == null ? List.of() : List.copyOf(templateParameterIds);
        }
    }

    /** Request to apply a model template to the active modeling document. */
    record ApplyRequest(
            String templateId,
            List<String> targetArtMeshIds,
            List<ArtMeshMapping> artMeshMappings,
            boolean replaceAutoMappings,
            IdMergeMode idMergeMode) {
        public ApplyRequest {
            Objects.requireNonNull(templateId, "templateId");
            targetArtMeshIds = targetArtMeshIds == null ? List.of() : List.copyOf(targetArtMeshIds);
            artMeshMappings = artMeshMappings == null ? List.of() : List.copyOf(artMeshMappings);
            idMergeMode = idMergeMode == null ? IdMergeMode.OVERWRITE : idMergeMode;
        }
    }

    /** Outcome of applying a model template to the active modeling document. */
    record ApplyResult(
            String templateId,
            IdMergeMode idMergeMode,
            List<ArtMeshMapping> appliedMappings,
            List<String> addedDeformerIds,
            List<String> addedParameterIds,
            int totalDeformerCount,
            int totalParameterCount) {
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
