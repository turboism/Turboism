package dev.turboism.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Package-private validation and capability-reading helpers for {@link HostVerificationEvidence}.
 */
final class HostVerificationEvidenceSupport {

    private HostVerificationEvidenceSupport() {}

    static void validateEditorSlices(
            final HostVerificationEvidence.Slice project,
            final List<Optional<HostVerificationEvidence.Slice>> editorSlices) {
        for (final Optional<HostVerificationEvidence.Slice> candidate : editorSlices) {
            if (candidate.isPresent()) {
                requireSameHostArtifact(project, candidate.orElseThrow());
            }
        }
    }

    static void requireSameHostArtifact(
            final HostVerificationEvidence.Slice project, final HostVerificationEvidence.Slice candidate) {
        requireSameHostClassLoader(project, candidate);
        final Path projectArtifact = normalize(project.verifiedArtifact());
        final Path candidateArtifact = normalize(candidate.verifiedArtifact());
        if (!projectArtifact.toString().equals(candidateArtifact.toString())) {
            throw new IllegalArgumentException("all Editor verification slices must use the same host artifact");
        }
    }

    static void requireSameHostClassLoader(
            final HostVerificationEvidence.Slice project, final HostVerificationEvidence.Slice candidate) {
        if (project.hostClassLoader() != candidate.hostClassLoader()) {
            throw new IllegalArgumentException("all host verification slices must use the same host classloader");
        }
    }

    static Set<String> declaredCapabilities(final Path record) {
        try {
            final JsonNode root = RuntimeJson.standard().readTree(Files.readAllBytes(record));
            final Set<String> ids = new LinkedHashSet<>();
            final JsonNode list = root.get("capabilityIds");
            if (list != null && list.isArray()) {
                list.forEach(node -> ids.add(node.asText()));
            }
            return Set.copyOf(ids);
        } catch (IOException | RuntimeException failure) {
            return Set.of();
        }
    }

    private static Path normalize(final Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    static HostVerificationEvidence withShapeCopyPaste(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                Optional.of(Objects.requireNonNull(slice, "shapeCopyPaste")),
                base.canvasOverlay(),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withCanvasOverlay(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                Optional.of(Objects.requireNonNull(slice, "canvasOverlay")),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withDeformBrush(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                Optional.of(Objects.requireNonNull(slice, "deformBrush")),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withEditorCommandModeling(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                Optional.of(Objects.requireNonNull(slice, "editorCommandModeling")),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withEditorCommandAnimation(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                Optional.of(Objects.requireNonNull(slice, "editorCommandAnimation")),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withEditorCommandExport(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                Optional.of(Objects.requireNonNull(slice, "editorCommandExport")),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withEditorCommandExtended(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                Optional.of(Objects.requireNonNull(slice, "editorCommandExtended")),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                base.deformBrush(),
                base.tempSnapshot());
    }

    static HostVerificationEvidence withTempSnapshot(
            final HostVerificationEvidence base, final HostVerificationEvidence.Slice slice) {
        return new HostVerificationEvidence(
                base.projectWorkspace(),
                base.clipMask(),
                base.editorModel(),
                base.coreRuntime(),
                base.mainToolbar(),
                base.embeddedPanel(),
                base.topMenu(),
                base.boundingBoxOverlayButton(),
                base.workspaceControl(),
                base.statusBar(),
                base.autoBackup(),
                base.editorFileCommands(),
                base.controlAppearance(),
                base.externalAppIntegration(),
                base.editorCommandModeling(),
                base.editorCommandAnimation(),
                base.editorCommandExport(),
                base.editorCommandExtended(),
                base.shapeCopyPaste(),
                base.canvasOverlay(),
                base.deformBrush(),
                Optional.of(Objects.requireNonNull(slice, "tempSnapshot")));
    }
}
