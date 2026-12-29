package dev.turboism.mapping.verification;

import java.util.Objects;
import java.util.Set;

/**
 * Combined runtime trust contract for the recent-files preview slice: the Recent
 * menu chain (embedded-panel slice) plus the current-project chain (project-workspace
 * slice), including the view-context history member the chain falls back to when the
 * focus-dependent current-document member reads null. No new verification record is
 * introduced — both chains are already pinned by the reviewed embedded-panel and
 * project-workspace records — so this contract only narrows each plan to the aliases
 * the recent-preview operations actually use.
 */
public final class RecentPreviewVerificationManifest {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "adapter.recent-preview";

    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS =
            Set.of("cubism.recent-file.read", "cubism.screenshot.capture", "ui.recent-preview.contribute");

    /** Member aliases used on the project-workspace plan (subset of its reviewed record). */
    public static final Set<String> PROJECT_MEMBER_ALIASES = Set.of(
            "cubism.app-controller.instance",
            "cubism.app-controller.current-document",
            "cubism.app-controller.view-context-history",
            "cubism.view-context.document",
            "cubism.document.file-content",
            "cubism.file-content.file");

    /** Class attestation anchors this contract pins for the members it invokes. */
    public static final Set<String> PROJECT_ATTESTATION_CLASS_ALIASES = Set.of("cubism.view-context.class");

    /** Aliases used on the project-workspace plan (subset of its reviewed record). */
    public static final Set<String> PROJECT_REQUIRED_ALIASES = projectRequiredAliases();

    private static Set<String> projectRequiredAliases() {
        final Set<String> aliases = new java.util.HashSet<>(PROJECT_MEMBER_ALIASES);
        aliases.addAll(PROJECT_ATTESTATION_CLASS_ALIASES);
        return Set.copyOf(aliases);
    }

    /** Aliases used on the embedded-panel plan (subset of its reviewed record). */
    public static final Set<String> PANEL_REQUIRED_ALIASES = Set.of(
            "cubism.ui-panel.app-controller.instance",
            "cubism.ui-panel.app-controller.main-frame",
            "cubism.ui-panel.main-frame.window",
            "cubism.ui-panel.window.menu-bar",
            "cubism.ui-panel.menu-bar.menus",
            "cubism.ui-panel.menu.swing");

    private RecentPreviewVerificationManifest() {}

    /**
     * Accepts only same-version reviewed resolver pairs on the same host artifact.
     *
     * @param projectResolver resolver backing the project/workspace slice
     * @param panelResolver resolver backing the embedded-panel slice
     * @return {@code true} when both resolvers authorize the recent-preview slice on the same host artifact
     */
    public static boolean authorizes(
            final VerifiedMemberResolver projectResolver, final VerifiedMemberResolver panelResolver) {
        if (projectResolver == null || panelResolver == null) {
            return false;
        }
        final String projectVersion = projectResolver.cubismVersion();
        final String panelVersion = panelResolver.cubismVersion();
        final boolean reviewed =
                projectVersion.equals(panelVersion) && ReviewedHostArtifacts.admitsFullRuntime(projectVersion);
        if (!reviewed) {
            return false;
        }
        if (projectResolver.hostClassLoader() != panelResolver.hostClassLoader()) {
            return false;
        }
        return projectResolver.authorizesFeature(
                        ProjectWorkspaceVerificationManifest.ADAPTER_SLICE_ID,
                        "cubism.project.read",
                        PROJECT_REQUIRED_ALIASES)
                && panelResolver.authorizesFeature(
                        EmbeddedPanelVerificationManifest.ADAPTER_SLICE_ID,
                        EmbeddedPanelVerificationManifest.CAPABILITY_ID,
                        PANEL_REQUIRED_ALIASES);
    }

    /**
     * Fails closed with an explicit message when the resolver pair is not authorized.
     *
     * @param projectResolver resolver backing the project/workspace slice
     * @param panelResolver resolver backing the embedded-panel slice
     */
    public static void requireAuthorized(
            final VerifiedMemberResolver projectResolver, final VerifiedMemberResolver panelResolver) {
        if (!authorizes(
                Objects.requireNonNull(projectResolver, "projectResolver"),
                Objects.requireNonNull(panelResolver, "panelResolver"))) {
            throw new IllegalArgumentException("resolvers do not authorize the complete recent-preview slice");
        }
    }
}
