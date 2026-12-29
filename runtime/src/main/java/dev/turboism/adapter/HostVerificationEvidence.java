package dev.turboism.adapter;

import dev.turboism.mapping.verification.SliceContract;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Strongly typed, local-only verification evidence for one host-session candidate.
 *
 * <p>Each slice is connection material: record-path changes, artifact-path changes, classloader
 * identity changes, and optional-slice presence changes require {@code HostSession} to replace the
 * complete adapter connection. Editor slices attest the same Editor artifact and defining
 * classloader. The Core slice attests its own Core artifact under that same classloader.</p>
 *
 * @param projectWorkspace the project workspace
 * @param clipMask the clip mask
 * @param editorModel the editor model
 * @param coreRuntime the core runtime
 * @param mainToolbar the main toolbar
 * @param embeddedPanel the embedded panel
 * @param topMenu the top menu
 * @param boundingBoxOverlayButton the bounding box overlay button
 * @param workspaceControl the workspace control
 * @param statusBar the status bar
 * @param autoBackup the auto backup
 * @param editorFileCommands the editor file commands
 * @param controlAppearance the control appearance
 * @param externalAppIntegration the external app integration
 * @param editorCommandModeling the editor command modeling
 * @param editorCommandAnimation the editor command animation
 * @param editorCommandExport the editor command export
 * @param editorCommandExtended the editor command extended
 * @param shapeCopyPaste the shape copy paste
 * @param canvasOverlay the canvas overlay
 */
public record HostVerificationEvidence(
        Slice projectWorkspace,
        Optional<Slice> clipMask,
        Optional<Slice> editorModel,
        Optional<Slice> coreRuntime,
        Optional<Slice> mainToolbar,
        Optional<Slice> embeddedPanel,
        Optional<Slice> topMenu,
        Optional<Slice> boundingBoxOverlayButton,
        Optional<Slice> workspaceControl,
        Optional<Slice> statusBar,
        Optional<Slice> autoBackup,
        Optional<Slice> editorFileCommands,
        Optional<Slice> controlAppearance,
        Optional<Slice> externalAppIntegration,
        Optional<Slice> editorCommandModeling,
        Optional<Slice> editorCommandAnimation,
        Optional<Slice> editorCommandExport,
        Optional<Slice> editorCommandExtended,
        Optional<Slice> shapeCopyPaste,
        Optional<Slice> canvasOverlay) {
    /**
     * Compatibility constructor for evidence created before the canvas overlay slice.
     *
     * @param projectWorkspace verified project workspace slice
     * @param clipMask optional verified clip-mask slice
     * @param editorModel optional verified editor-model slice
     * @param coreRuntime optional verified core-runtime slice
     * @param mainToolbar optional verified main-toolbar slice
     * @param embeddedPanel optional verified embedded-panel slice
     * @param topMenu optional verified top-menu slice
     * @param boundingBoxOverlayButton optional verified bounding-box overlay button slice
     * @param workspaceControl optional verified workspace-control slice
     * @param statusBar optional verified status-bar slice
     * @param autoBackup optional verified auto-backup slice
     * @param editorFileCommands optional verified editor file-commands slice
     * @param controlAppearance optional verified control-appearance slice
     * @param externalAppIntegration optional verified external app integration slice
     * @param editorCommandModeling optional verified modeling-command slice
     * @param editorCommandAnimation optional verified animation-command slice
     * @param editorCommandExport optional verified export-command slice
     * @param editorCommandExtended optional verified extended-command slice
     * @param shapeCopyPaste optional verified shape copy/paste slice
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> coreRuntime,
            final Optional<Slice> mainToolbar,
            final Optional<Slice> embeddedPanel,
            final Optional<Slice> topMenu,
            final Optional<Slice> boundingBoxOverlayButton,
            final Optional<Slice> workspaceControl,
            final Optional<Slice> statusBar,
            final Optional<Slice> autoBackup,
            final Optional<Slice> editorFileCommands,
            final Optional<Slice> controlAppearance,
            final Optional<Slice> externalAppIntegration,
            final Optional<Slice> editorCommandModeling,
            final Optional<Slice> editorCommandAnimation,
            final Optional<Slice> editorCommandExport,
            final Optional<Slice> editorCommandExtended,
            final Optional<Slice> shapeCopyPaste) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                Optional.empty());
    }
    /**
     * Compatibility constructor for evidence created before the shape copy/paste slice.
     *
     * @param projectWorkspace verified project workspace slice
     * @param clipMask optional verified clip-mask slice
     * @param editorModel optional verified editor-model slice
     * @param coreRuntime optional verified core-runtime slice
     * @param mainToolbar optional verified main-toolbar slice
     * @param embeddedPanel optional verified embedded-panel slice
     * @param topMenu optional verified top-menu slice
     * @param boundingBoxOverlayButton optional verified bounding-box overlay button slice
     * @param workspaceControl optional verified workspace-control slice
     * @param statusBar optional verified status-bar slice
     * @param autoBackup optional verified auto-backup slice
     * @param editorFileCommands optional verified editor file-commands slice
     * @param controlAppearance optional verified control-appearance slice
     * @param externalAppIntegration optional verified external-app-integration slice
     * @param editorCommandModeling optional verified modeling editor-command slice
     * @param editorCommandAnimation optional verified animation editor-command slice
     * @param editorCommandExport optional verified export editor-command slice
     * @param editorCommandExtended optional verified extended editor-command slice
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> coreRuntime,
            final Optional<Slice> mainToolbar,
            final Optional<Slice> embeddedPanel,
            final Optional<Slice> topMenu,
            final Optional<Slice> boundingBoxOverlayButton,
            final Optional<Slice> workspaceControl,
            final Optional<Slice> statusBar,
            final Optional<Slice> autoBackup,
            final Optional<Slice> editorFileCommands,
            final Optional<Slice> controlAppearance,
            final Optional<Slice> externalAppIntegration,
            final Optional<Slice> editorCommandModeling,
            final Optional<Slice> editorCommandAnimation,
            final Optional<Slice> editorCommandExport,
            final Optional<Slice> editorCommandExtended) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                Optional.empty());
    }
    /**
     * Compatibility constructor for evidence created before the four domain command slices.
     *
     * @param projectWorkspace verified project workspace slice
     * @param clipMask optional verified clip-mask slice
     * @param editorModel optional verified editor-model slice
     * @param coreRuntime optional verified core-runtime slice
     * @param mainToolbar optional verified main-toolbar slice
     * @param embeddedPanel optional verified embedded-panel slice
     * @param topMenu optional verified top-menu slice
     * @param boundingBoxOverlayButton optional verified bounding-box overlay button slice
     * @param workspaceControl optional verified workspace-control slice
     * @param statusBar optional verified status-bar slice
     * @param autoBackup optional verified auto-backup slice
     * @param editorFileCommands optional verified editor file-commands slice
     * @param controlAppearance optional verified control-appearance slice
     * @param externalAppIntegration optional verified external-app-integration slice
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> coreRuntime,
            final Optional<Slice> mainToolbar,
            final Optional<Slice> embeddedPanel,
            final Optional<Slice> topMenu,
            final Optional<Slice> boundingBoxOverlayButton,
            final Optional<Slice> workspaceControl,
            final Optional<Slice> statusBar,
            final Optional<Slice> autoBackup,
            final Optional<Slice> editorFileCommands,
            final Optional<Slice> controlAppearance,
            final Optional<Slice> externalAppIntegration) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }
    /**
     * Compatibility constructor for evidence created before the distinct Core artifact slice.
     *
     * @param projectWorkspace the project workspace
     * @param clipMask the clip mask
     * @param editorModel the editor model
     * @param mainToolbar the main toolbar
     * @param embeddedPanel the embedded panel
     * @param topMenu the top menu
     * @param boundingBoxOverlayButton the bounding box overlay button
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> mainToolbar,
            final Optional<Slice> embeddedPanel,
            final Optional<Slice> topMenu,
            final Optional<Slice> boundingBoxOverlayButton) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                Optional.empty(),
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a new {@code HostVerificationEvidence} instance.
     *
     * @param projectWorkspace the project workspace
     * @param clipMask the clip mask
     * @param editorModel the editor model
     * @param mainToolbar the main toolbar
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> mainToolbar) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                Optional.empty(),
                mainToolbar,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a new {@code HostVerificationEvidence} instance.
     *
     * @param projectWorkspace the project workspace
     * @param clipMask the clip mask
     * @param editorModel the editor model
     * @param mainToolbar the main toolbar
     * @param embeddedPanel the embedded panel
     */
    public HostVerificationEvidence(
            final Slice projectWorkspace,
            final Optional<Slice> clipMask,
            final Optional<Slice> editorModel,
            final Optional<Slice> mainToolbar,
            final Optional<Slice> embeddedPanel) {
        this(
                projectWorkspace,
                clipMask,
                editorModel,
                Optional.empty(),
                mainToolbar,
                embeddedPanel,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a new {@code HostVerificationEvidence} instance.
     *
     * @param projectWorkspace the project workspace
     * @param clipMask the clip mask
     * @param editorModel the editor model
     * @param coreRuntime the core runtime
     * @param mainToolbar the main toolbar
     * @param embeddedPanel the embedded panel
     * @param topMenu the top menu
     * @param boundingBoxOverlayButton the bounding box overlay button
     * @param workspaceControl the workspace control
     * @param statusBar the status bar
     * @param autoBackup the auto backup
     * @param editorFileCommands the editor file commands
     * @param controlAppearance the control appearance
     * @param externalAppIntegration the external app integration
     * @param editorCommandModeling the editor command modeling
     * @param editorCommandAnimation the editor command animation
     * @param editorCommandExport the editor command export
     * @param editorCommandExtended the editor command extended
     * @param shapeCopyPaste the shape copy paste
     * @param canvasOverlay the canvas overlay
     */
    public HostVerificationEvidence {
        projectWorkspace = Objects.requireNonNull(projectWorkspace, "projectWorkspace");
        clipMask = Objects.requireNonNull(clipMask, "clipMask");
        editorModel = Objects.requireNonNull(editorModel, "editorModel");
        coreRuntime = Objects.requireNonNull(coreRuntime, "coreRuntime");
        mainToolbar = Objects.requireNonNull(mainToolbar, "mainToolbar");
        embeddedPanel = Objects.requireNonNull(embeddedPanel, "embeddedPanel");
        topMenu = Objects.requireNonNull(topMenu, "topMenu");
        boundingBoxOverlayButton = Objects.requireNonNull(boundingBoxOverlayButton, "boundingBoxOverlayButton");
        workspaceControl = Objects.requireNonNull(workspaceControl, "workspaceControl");
        statusBar = Objects.requireNonNull(statusBar, "statusBar");
        autoBackup = Objects.requireNonNull(autoBackup, "autoBackup");
        editorFileCommands = Objects.requireNonNull(editorFileCommands, "editorFileCommands");
        controlAppearance = Objects.requireNonNull(controlAppearance, "controlAppearance");
        externalAppIntegration = Objects.requireNonNull(externalAppIntegration, "externalAppIntegration");
        editorCommandModeling = Objects.requireNonNull(editorCommandModeling, "editorCommandModeling");
        editorCommandAnimation = Objects.requireNonNull(editorCommandAnimation, "editorCommandAnimation");
        editorCommandExport = Objects.requireNonNull(editorCommandExport, "editorCommandExport");
        editorCommandExtended = Objects.requireNonNull(editorCommandExtended, "editorCommandExtended");
        shapeCopyPaste = Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
        canvasOverlay = Objects.requireNonNull(canvasOverlay, "canvasOverlay");
        if (clipMask.isPresent()) {
            requireSameHostArtifact(projectWorkspace, clipMask.orElseThrow());
        }
        if (editorModel.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorModel.orElseThrow());
        }
        if (coreRuntime.isPresent()) {
            requireSameHostClassLoader(projectWorkspace, coreRuntime.orElseThrow());
        }
        if (mainToolbar.isPresent()) {
            requireSameHostArtifact(projectWorkspace, mainToolbar.orElseThrow());
        }
        if (embeddedPanel.isPresent()) {
            requireSameHostArtifact(projectWorkspace, embeddedPanel.orElseThrow());
        }
        if (topMenu.isPresent()) {
            requireSameHostArtifact(projectWorkspace, topMenu.orElseThrow());
        }
        if (boundingBoxOverlayButton.isPresent()) {
            requireSameHostArtifact(projectWorkspace, boundingBoxOverlayButton.orElseThrow());
        }
        if (workspaceControl.isPresent()) {
            requireSameHostArtifact(projectWorkspace, workspaceControl.orElseThrow());
        }
        if (statusBar.isPresent()) {
            requireSameHostArtifact(projectWorkspace, statusBar.orElseThrow());
        }
        if (autoBackup.isPresent()) {
            requireSameHostArtifact(projectWorkspace, autoBackup.orElseThrow());
        }
        if (editorFileCommands.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorFileCommands.orElseThrow());
        }
        if (controlAppearance.isPresent()) {
            requireSameHostArtifact(projectWorkspace, controlAppearance.orElseThrow());
        }
        if (externalAppIntegration.isPresent()) {
            requireSameHostArtifact(projectWorkspace, externalAppIntegration.orElseThrow());
        }
        if (editorCommandModeling.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorCommandModeling.orElseThrow());
        }
        if (editorCommandAnimation.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorCommandAnimation.orElseThrow());
        }
        if (editorCommandExport.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorCommandExport.orElseThrow());
        }
        if (editorCommandExtended.isPresent()) {
            requireSameHostArtifact(projectWorkspace, editorCommandExtended.orElseThrow());
        }
        if (shapeCopyPaste.isPresent()) {
            requireSameHostArtifact(projectWorkspace, shapeCopyPaste.orElseThrow());
        }
        if (canvasOverlay.isPresent()) {
            requireSameHostArtifact(projectWorkspace, canvasOverlay.orElseThrow());
        }
    }

    private static void requireSameHostArtifact(final Slice project, final Slice candidate) {
        requireSameHostClassLoader(project, candidate);
        final Path projectArtifact = normalize(project.verifiedArtifact());
        final Path candidateArtifact = normalize(candidate.verifiedArtifact());
        if (!projectArtifact.toString().equals(candidateArtifact.toString())) {
            throw new IllegalArgumentException("all Editor verification slices must use the same host artifact");
        }
    }

    private static void requireSameHostClassLoader(final Slice project, final Slice candidate) {
        if (project.hostClassLoader() != candidate.hostClassLoader()) {
            throw new IllegalArgumentException("all host verification slices must use the same host classloader");
        }
    }

    private static Path normalize(final Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    /**
     * Evidence carrying only the mandatory project/workspace slice.
     *
     * @param projectWorkspace the verified project/workspace slice
     * @return evidence with every optional slice absent
     */
    public static HostVerificationEvidence projectOnly(final Slice projectWorkspace) {
        return new HostVerificationEvidence(
                projectWorkspace,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Evidence carrying the project/workspace and clip-mask slices.
     *
     * @param projectWorkspace the verified project/workspace slice
     * @param clipMask the verified clip-mask slice
     * @return evidence with those two slices present
     */
    public static HostVerificationEvidence withClipMask(final Slice projectWorkspace, final Slice clipMask) {
        return projectOnly(projectWorkspace).addingClipMask(clipMask);
    }

    /**
     * Evidence carrying the project/workspace and Editor-model slices.
     *
     * @param projectWorkspace the verified project/workspace slice
     * @param editorModel the verified Editor-model slice
     * @return evidence with those two slices present
     */
    public static HostVerificationEvidence withEditorModel(final Slice projectWorkspace, final Slice editorModel) {
        return projectOnly(projectWorkspace).addingEditorModel(editorModel);
    }

    /**
     * Returns a copy that also carries the verified clip-mask slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified clip-mask slice
     * @return a copy with the clip-mask slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingClipMask(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                Optional.of(Objects.requireNonNull(slice, "clipMask")),
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified Editor-model slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified Editor-model slice
     * @return a copy with the Editor-model slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorModel(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                Optional.of(Objects.requireNonNull(slice, "editorModel")),
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified Cubism Core runtime slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified Cubism Core runtime slice
     * @return a copy with the Cubism Core runtime slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingCoreRuntime(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                Optional.of(Objects.requireNonNull(slice, "coreRuntime")),
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified native main-toolbar slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified native main-toolbar slice
     * @return a copy with the native main-toolbar slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingMainToolbar(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                Optional.of(Objects.requireNonNull(slice, "mainToolbar")),
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified embedded-panel slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified embedded-panel slice
     * @return a copy with the embedded-panel slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEmbeddedPanel(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                Optional.of(Objects.requireNonNull(slice, "embeddedPanel")),
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified top-menu slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified top-menu slice
     * @return a copy with the top-menu slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingTopMenu(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                Optional.of(Objects.requireNonNull(slice, "topMenu")),
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified bounding-box overlay button slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified bounding-box overlay button slice
     * @return a copy with the bounding-box overlay button slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingBoundingBoxOverlayButton(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                Optional.of(Objects.requireNonNull(slice, "boundingBoxOverlayButton")),
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified workspace-control slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param slice the verified workspace-control slice
     * @return a copy with the workspace-control slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingWorkspaceControl(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                Optional.of(Objects.requireNonNull(slice, "workspaceControl")),
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified native status-bar slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param statusBar the verified native status-bar slice
     * @return a copy with the native status-bar slice present
     * @throws NullPointerException when {@code statusBar} is null
     */
    public HostVerificationEvidence addingStatusBar(final Slice statusBar) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                Optional.of(Objects.requireNonNull(statusBar, "statusBar")),
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified auto-backup slice.
     *
     * <p>Evidence is immutable, so adding a slice produces new connection material and
     * makes the host session replace the whole adapter connection.</p>
     *
     * @param autoBackupSlice the verified auto-backup slice
     * @return a copy with the auto-backup slice present
     * @throws NullPointerException when {@code autoBackupSlice} is null
     */
    public HostVerificationEvidence addingAutoBackup(final Slice autoBackupSlice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                Optional.of(Objects.requireNonNull(autoBackupSlice, "autoBackup")),
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified typed file-command slice.
     *
     * <p>The slice pins only the app-controller, view-context and document selectors that the
     * typed file commands replay, so a host without the unrelated top-menu selectors still
     * admits save and open.</p>
     *
     * @param slice the verified typed file-command slice
     * @return a copy with the typed file-command slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorFileCommands(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                Optional.of(Objects.requireNonNull(slice, "editorFileCommands")),
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified native control-appearance slice.
     *
     * <p>The slice pins the version-specific member names of the native parameter and
     * deformer rows. Palette filtering therefore reads the deformer node-source accessor
     * name from this record instead of restating a version map in the UI layer.</p>
     *
     * @param slice the verified control-appearance slice
     * @return a copy with the control-appearance slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingControlAppearance(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                Optional.of(Objects.requireNonNull(slice, "controlAppearance")),
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the external-application integration slice.
     *
     * <p>The slice pins the {@code com/live2d/cubism/doc/webSocket/*} members the typed
     * external-application commands replay. That package does not exist before Cubism 5.1.00,
     * so binding it separately keeps a host without it from withdrawing the whole top menu.</p>
     *
     * @param slice the verified external-application integration slice
     * @return a copy with the external-application integration slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingExternalAppIntegration(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                Optional.of(Objects.requireNonNull(slice, "externalAppIntegration")),
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified modeling command slice.
     *
     * @param slice the verified modeling command slice
     * @return a copy with the modeling command slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorCommandModeling(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                Optional.of(Objects.requireNonNull(slice, "editorCommandModeling")),
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified animation command slice.
     *
     * @param slice the verified animation command slice
     * @return a copy with the animation command slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorCommandAnimation(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                Optional.of(Objects.requireNonNull(slice, "editorCommandAnimation")),
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified export command slice.
     *
     * @param slice the verified export command slice
     * @return a copy with the export command slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorCommandExport(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                Optional.of(Objects.requireNonNull(slice, "editorCommandExport")),
                editorCommandExtended,
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified extended command slice.
     *
     * @param slice the verified extended command slice
     * @return a copy with the extended command slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingEditorCommandExtended(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                Optional.of(Objects.requireNonNull(slice, "editorCommandExtended")),
                shapeCopyPaste,
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified shape copy/paste slice.
     *
     * @param slice the verified shape copy/paste slice
     * @return a copy with the shape copy/paste slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingShapeCopyPaste(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                Optional.of(Objects.requireNonNull(slice, "shapeCopyPaste")),
                canvasOverlay);
    }

    /**
     * Returns a copy that also carries the verified canvas overlay slice.
     *
     * @param slice the verified canvas overlay slice
     * @return a copy with the canvas overlay slice present
     * @throws NullPointerException when {@code slice} is null
     */
    public HostVerificationEvidence addingCanvasOverlay(final Slice slice) {
        return new HostVerificationEvidence(
                projectWorkspace,
                clipMask,
                editorModel,
                coreRuntime,
                mainToolbar,
                embeddedPanel,
                topMenu,
                boundingBoxOverlayButton,
                workspaceControl,
                statusBar,
                autoBackup,
                editorFileCommands,
                controlAppearance,
                externalAppIntegration,
                editorCommandModeling,
                editorCommandAnimation,
                editorCommandExport,
                editorCommandExtended,
                shapeCopyPaste,
                Optional.of(Objects.requireNonNull(slice, "canvasOverlay")));
    }

    /**
     * Exact record, artifact, and defining classloader for one verified adapter slice.
     *
     * <p>{@code contract} is the admission binding chosen by host compatibility
     * resolution: empty for exact reviewed slices, present for slices admitted
     * structurally against an unreviewed host. A changed contract is changed
     * connection material and forces reconnection.</p>
     *
     * @param reviewedRecord the reviewed record
     * @param verifiedArtifact the verified artifact
     * @param hostClassLoader the host class loader
     * @param contract the contract
     */
    public record Slice(
            Path reviewedRecord, Path verifiedArtifact, ClassLoader hostClassLoader, Optional<SliceContract> contract) {
        /**
         * Creates a new {@code Slice} instance.
         *
         * @param reviewedRecord the reviewed record
         * @param verifiedArtifact the verified artifact
         * @param hostClassLoader the host class loader
         * @param contract the contract
         */
        public Slice {
            reviewedRecord = Objects.requireNonNull(reviewedRecord, "reviewedRecord");
            verifiedArtifact = Objects.requireNonNull(verifiedArtifact, "verifiedArtifact");
            hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
            contract = Objects.requireNonNull(contract, "contract");
        }

        /**
         * Exact-review convenience constructor: no compatibility contract.
         *
         * @param reviewedRecord reviewed record path
         * @param verifiedArtifact artifact the record attests
         * @param hostClassLoader defining classloader
         */
        public Slice(final Path reviewedRecord, final Path verifiedArtifact, final ClassLoader hostClassLoader) {
            this(reviewedRecord, verifiedArtifact, hostClassLoader, Optional.empty());
        }

        /**
         * The capability ids this slice actually admitted. A carried contract
         * answers first — compatibility admission already stripped
         * hook-dependent ids — while contractless slices fall back to the
         * bound record's declared capability list. An unreadable record yields
         * an empty set, which fails API availability closed.
         *
         * @return immutable capability-id set for this slice's admission
         */
        public Set<String> capabilities() {
            return contract.map(SliceContract::capabilities).orElseGet(() -> declaredCapabilities(reviewedRecord));
        }

        private static Set<String> declaredCapabilities(final Path record) {
            try {
                final com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(java.nio.file.Files.readAllBytes(record));
                final Set<String> ids = new LinkedHashSet<>();
                final com.fasterxml.jackson.databind.JsonNode list = root.get("capabilityIds");
                if (list != null && list.isArray()) {
                    list.forEach(node -> ids.add(node.asText()));
                }
                return Set.copyOf(ids);
            } catch (java.io.IOException | RuntimeException failure) {
                return Set.of();
            }
        }

        @Override
        public String toString() {
            return "Slice[verificationMaterial=redacted]";
        }
    }
}
