package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.CubismFacadeNarrowable;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContributionService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.ui.UserFileHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Cubism model, editing, command, transaction, history, and {@link CubismFacade} narrowing
 * permission rules for {@link GatewayPermissionPolicy}.
 */
final class GatewayCubismDomainPolicy {

    private static final Set<String> EXTERNAL_APP_LINK_READ_METHODS =
            Set.of("isAvailable", "status", "activeSessions", "getAuth", "listAuthorizedClients");
    private static final Set<String> DEFORM_PATH_READ_METHODS = Set.of("inspect", "inspectTarget");
    private static final Set<String> DEFORM_BRUSH_READ_METHODS =
            Set.of("isAvailable", "capabilities", "read", "readAll");
    private static final Set<String> TEMP_SNAPSHOT_READ_METHODS = Set.of("isAvailable", "state");
    private static final Set<String> OW_PROJECT_READ_METHODS = Set.of("capabilities", "readState");

    static final HandleCapabilityScope SCOPE_CUBISM_MODEL_WRITE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
    static final HandleCapabilityScope SCOPE_CUBISM_MODEL_OBSERVE_READ = HandleCapabilityScope.readOnlyAny(
            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
    static final HandleCapabilityScope SCOPE_CUBISM_MODEL_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_MODEL_READ);
    static final HandleCapabilityScope SCOPE_CUBISM_ANY_READ =
            HandleCapabilityScope.readOnlyAny(GatewayPermissionPrimitives.CUBISM_ANY_READ_PERMISSIONS);
    static final HandleCapabilityScope SCOPE_PROJECT_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
    static final HandleCapabilityScope SCOPE_RECENT_FILE_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
    static final HandleCapabilityScope SCOPE_CUBISM_BACKUP_OBSERVE =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
    static final HandleCapabilityScope SCOPE_CUBISM_EDIT =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_EDIT);
    static final HandleCapabilityScope SCOPE_DEFORM_BRUSH_ACCESS = HandleCapabilityScope.full(
            Set.of(), Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_EDIT));
    static final HandleCapabilityScope SCOPE_TEMP_SNAPSHOT_ACCESS = HandleCapabilityScope.full(
            Set.of(), Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_EDIT));
    static final HandleCapabilityScope SCOPE_NETWORK_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_NETWORK);
    static final HandleCapabilityScope SCOPE_NETWORK_PROCESS = HandleCapabilityScope.full(
            Set.of(PermissionIds.TURBOISM_NETWORK, PermissionIds.TURBOISM_PROCESS), Set.of());
    static final HandleCapabilityScope SCOPE_CUBISM_MODEL_WRITE_AND_EDIT = HandleCapabilityScope.full(
            Set.of(
                    PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                    PermissionIds.TURBOISM_CUBISM_EDIT),
            Set.of());
    static final HandleCapabilityScope SCOPE_UI_FILE_CHOOSER_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
    static final HandleCapabilityScope SCOPE_AUTOMESH_CONTRIBUTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);

    private GatewayCubismDomainPolicy() {}

    static GatewayPermissionPrimitives.ExplicitDomain resolvePreFacadeCubismDomain(final Class<?> concreteClass) {
        if (ModelingToolRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.MAIN_TOOLBAR;
        }
        if (MeshToolRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.MESH_TOOL;
        }
        if (ExportSettingsContributionService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.EXPORT_SETTINGS_CONTRIBUTION;
        }
        if (RecentFileService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.RECENT_FILE;
        }
        if (ScreenshotCaptureService.class.isAssignableFrom(concreteClass)
                || PreviewFrameService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.SCREENSHOT_OR_PREVIEW;
        }
        if (RecentPreviewContributionService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.RECENT_PREVIEW_CONTRIBUTION;
        }
        if (RecentPreviewCacheService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.RECENT_PREVIEW_CACHE;
        }
        if (ProjectWorkTimeService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PROJECT_WORK_TIME;
        }
        if (EditorAutoBackupService.class.isAssignableFrom(concreteClass)
                || BackupArtifactHandle.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.EDITOR_AUTO_BACKUP;
        }
        return GatewayPermissionPrimitives.ExplicitDomain.NONE;
    }

    static GatewayPermissionPrimitives.ExplicitDomain resolvePostFacadeCubismDomain(
            final Class<?> concreteClass, final boolean isRecord, final boolean cubismEditType) {
        if (!isRecord && cubismEditType) {
            return GatewayPermissionPrimitives.ExplicitDomain.CUBISM_EDIT;
        }
        if (FileChooserHistoryService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.FILE_CHOOSER_HISTORY;
        }
        if (AutoMeshAlgorithmRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.AUTO_MESH_ALGORITHM;
        }
        if (TemporaryDeformToolRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.TEMPORARY_DEFORM_TOOL;
        }
        if (EditorCommandService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.EDITOR_COMMAND;
        }
        if (AuthoringTransactionService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.AUTHORING_TRANSACTION;
        }
        if (ExternalAppLinkService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.EXTERNAL_APP_LINK;
        }
        if (SkinningService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.SKINNING;
        }
        if (DeformPathService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.DEFORM_PATH;
        }
        if (DeformBrushService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.DEFORM_BRUSH;
        }
        if (ModelingTempSnapshotService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.TEMP_SNAPSHOT;
        }
        if (OwProjectService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.OW_PROJECT;
        }
        return GatewayPermissionPrimitives.ExplicitDomain.NONE;
    }

    static HandleCapabilityScope enforceCubismExplicitDomain(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds) {
        return switch (metadata.explicitDomain()) {
            case RECENT_FILE -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
                yield SCOPE_RECENT_FILE_READ;
            }
            case PROJECT_WORK_TIME -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                yield SCOPE_PROJECT_READ;
            }
            case EDITOR_AUTO_BACKUP -> {
                if (argCount == 0 && GatewayPermissionPrimitives.isTerminalVerb(memberName)) {
                    yield null;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
                yield SCOPE_CUBISM_BACKUP_OBSERVE;
            }
            case CUBISM_EDIT -> {
                if (argCount == 0
                        && GatewayPermissionPrimitives.isZeroArgTerminal(
                                metadata.publicSdkZeroArgTerminals(), memberName)) {
                    yield null;
                }
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_EDIT;
            }
            case FILE_CHOOSER_HISTORY -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
                yield SCOPE_UI_FILE_CHOOSER_READ;
            }
            case AUTO_MESH_ALGORITHM -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);
                yield SCOPE_AUTOMESH_CONTRIBUTE;
            }
            case TEMPORARY_DEFORM_TOOL -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case EDITOR_COMMAND -> {
                if ("available".equals(memberName)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case AUTHORING_TRANSACTION -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case EXTERNAL_APP_LINK -> {
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_NETWORK);
                if (EXTERNAL_APP_LINK_READ_METHODS.contains(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_NETWORK_READ;
                }
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_PROCESS);
                yield SCOPE_NETWORK_PROCESS;
            }
            case SKINNING -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if ("inspect".equals(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_MODEL_WRITE_AND_EDIT;
            }
            case DEFORM_PATH -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if (DEFORM_PATH_READ_METHODS.contains(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_MODEL_WRITE_AND_EDIT;
            }
            case DEFORM_BRUSH -> {
                if (DEFORM_BRUSH_READ_METHODS.contains(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_EDIT;
            }
            case TEMP_SNAPSHOT -> {
                if (TEMP_SNAPSHOT_READ_METHODS.contains(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_EDIT;
            }
            case OW_PROJECT -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if (OW_PROJECT_READ_METHODS.contains(memberName)
                        || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            default -> throw new IllegalStateException("Unexpected Cubism domain: " + metadata.explicitDomain());
        };
    }

    static boolean isCubismExplicitDomain(final GatewayPermissionPrimitives.ExplicitDomain domain) {
        return switch (domain) {
            case RECENT_FILE,
                    PROJECT_WORK_TIME,
                    EDITOR_AUTO_BACKUP,
                    CUBISM_EDIT,
                    FILE_CHOOSER_HISTORY,
                    AUTO_MESH_ALGORITHM,
                    TEMPORARY_DEFORM_TOOL,
                    EDITOR_COMMAND,
                    AUTHORING_TRANSACTION,
                    EXTERNAL_APP_LINK,
                    SKINNING,
                    DEFORM_PATH,
                    DEFORM_BRUSH,
                    TEMP_SNAPSHOT,
                    OW_PROJECT -> true;
            default -> false;
        };
    }

    static HandleCapabilityScope enforceCubismDomain(
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds) {
        if (!GatewayPermissionPrimitives.hasAnyCubismReadPermission(grantedPermissionIds)) {
            throw new CubismPermissionException(
                    "Missing required permission: " + PermissionIds.TURBOISM_CUBISM_MODEL_READ);
        }
        if (!readOnly && !GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
            GatewayPermissionPrimitives.requirePermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return SCOPE_CUBISM_MODEL_WRITE;
        }
        return SCOPE_CUBISM_ANY_READ;
    }

    static Object unavailableCubismContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        return switch (methodName) {
            case "selectionQuery" ->
                GatewayPermissionPrimitives.hasAnyCubismReadPermission(scriptPermissions)
                        ? null
                        : SelectionQueryService.unavailable();
            case "modelHierarchyQuery" ->
                GatewayPermissionPrimitives.hasAnyCubismReadPermission(scriptPermissions)
                        ? null
                        : ModelHierarchyQueryService.unavailable();
            case "cubismRead" ->
                GatewayPermissionPrimitives.hasAnyCubismReadPermission(scriptPermissions)
                        ? null
                        : CubismReadCapabilityService.unavailable();
            case "modelObjects" ->
                GatewayPermissionPrimitives.hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)
                        ? null
                        : ModelObjectService.unavailable();
            default -> null;
        };
    }

    @SuppressWarnings(
            "deprecation") // Retains deprecated PhysicsEditorService permission policy for plugin compatibility
    static Boolean isCubismServicePermitted(final Class<?> serviceType, final Set<String> granted) {
        if (serviceType == PhysicsEditorService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == MeshEditService.class
                || serviceType == MeshMirrorControl.class
                || serviceType == ModelingGuideService.class
                || serviceType == ArtMeshMirrorService.class
                || serviceType == WarpAltMirrorParticipation.class
                || serviceType == ObjectMirrorRelationService.class
                || serviceType == ModelObjectService.class
                || serviceType == ModelSelectionService.class
                || serviceType == EditorCommandService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == MeshEditContributionSurface.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
        }
        if (serviceType == SelectionQueryService.class
                || serviceType == ModelHierarchyQueryService.class
                || serviceType == CubismReadCapabilityService.class
                || serviceType == CubismClipMaskService.class) {
            return GatewayPermissionPrimitives.hasAnyCubismReadPermission(granted);
        }
        if (serviceType == AuthoringTransactionService.class || serviceType == TemporaryDeformToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == ProjectWorkTimeService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
        }
        if (serviceType == ModelingToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
        }
        if (serviceType == MeshToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
        }
        if (serviceType == ExportSettingsContributionService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
        }
        if (serviceType == RecentFileService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
        }
        if (serviceType == ScreenshotCaptureService.class || serviceType == PreviewFrameService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_VIEWPORT_READ);
        }
        if (serviceType == RecentPreviewContributionService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
        }
        if (serviceType == RecentPreviewCacheService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted,
                    PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                    PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
        }
        if (serviceType == EditorAutoBackupService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        }
        if (serviceType == FileChooserHistoryService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
        }
        if (serviceType == AutoMeshAlgorithmRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);
        }
        if (serviceType == DocumentArchiveExtensionService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_ARCHIVE_READ, PermissionIds.TURBOISM_CUBISM_ARCHIVE_WRITE);
        }
        return null;
    }

    static CubismFacade narrowCubismFacadeCached(
            final CubismFacade delegateCubism,
            final List<PluginPermission> filteredPermissions,
            final Set<String> effectivePermissionIds,
            final AtomicReference<NarrowedCubismFacadeEntry> cache) {
        if (delegateCubism == null) {
            throw new CubismPermissionException(
                    "Narrowed script session denied CubismFacade access because delegate CubismFacade is null");
        }
        final NarrowedCubismFacadeEntry cached = cache.get();
        if (cached != null && cached.delegate == delegateCubism) {
            return cached.narrowed;
        }
        final CubismFacade narrowedFacade = delegateCubism instanceof CubismFacadeNarrowable narrowable
                ? Objects.requireNonNull(narrowable.narrowPermissions(filteredPermissions), "narrowedCubismFacade")
                : wrapFallbackCubismFacade(delegateCubism, effectivePermissionIds);
        final NarrowedCubismFacadeEntry entry = new NarrowedCubismFacadeEntry(delegateCubism, narrowedFacade);
        if (cache.compareAndSet(cached, entry)) {
            return narrowedFacade;
        }
        final NarrowedCubismFacadeEntry winner = cache.get();
        return winner != null && winner.delegate == delegateCubism ? winner.narrowed : narrowedFacade;
    }

    private static CubismFacade wrapFallbackCubismFacade(
            final CubismFacade delegateCubism, final Set<String> effectivePermissionIds) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                new FallbackCubismInvocationHandler(delegateCubism, CubismFacade.class, effectivePermissionIds, null));
    }

    private static Object wrapFallbackResult(
            final Object result,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (result == null) {
            return null;
        }
        if (result instanceof Optional<?> opt) {
            if (opt.isEmpty()) {
                return opt;
            }
            final Object inner = opt.get();
            final Object wrapped = wrapFallbackSdkObject(inner, null, effectivePermissionIds, propagatedScope);
            return wrapped == inner ? opt : Optional.of(wrapped);
        }
        if (result instanceof List<?> list) {
            if (list.isEmpty()) {
                return list;
            }
            boolean changed = false;
            final List<Object> wrappedItems = new ArrayList<>(list.size());
            for (final Object item : list) {
                final Object wrapped = wrapFallbackSdkObject(item, null, effectivePermissionIds, propagatedScope);
                if (wrapped != item) {
                    changed = true;
                }
                wrappedItems.add(wrapped);
            }
            return changed ? Collections.unmodifiableList(wrappedItems) : list;
        }
        return wrapFallbackSdkObject(result, declaredReturnType, effectivePermissionIds, propagatedScope);
    }

    private static Object wrapFallbackSdkObject(
            final Object value,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (value == null || value instanceof Enum<?>) {
            return value;
        }
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof FallbackCubismInvocationHandler) {
            return value;
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && !declaredReturnType.isInterface()) {
            return value;
        }
        final GatewayPermissionPolicy.ClassPermissionMetadata metadata =
                GatewayPermissionPolicy.metadataFor(value.getClass());
        if (metadata.unprivilegedSdkValueType() || metadata.unprivilegedInfrastructure()) {
            return value;
        }
        final LinkedHashSet<Class<?>> proxyInterfaces = new LinkedHashSet<>();
        for (final Class<?> sdkType : metadata.publicSdkTypes()) {
            if (sdkType.isInterface() && Modifier.isPublic(sdkType.getModifiers())) {
                proxyInterfaces.add(sdkType);
            }
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()) {
            if (!declaredReturnType.isInstance(value)) {
                return value;
            }
            proxyInterfaces.add(declaredReturnType);
        }
        if (proxyInterfaces.isEmpty()) {
            return value;
        }
        final Class<?> primaryInterface =
                declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()
                        ? declaredReturnType
                        : proxyInterfaces.iterator().next();
        return Proxy.newProxyInstance(
                primaryInterface.getClassLoader(),
                proxyInterfaces.toArray(new Class<?>[0]),
                new FallbackCubismInvocationHandler(value, primaryInterface, effectivePermissionIds, propagatedScope));
    }

    private static boolean isGeneratedReadOnly(final Class<?> primaryInterface, final Method method) {
        int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                primaryInterface.getName(), method.getName(), method.getParameterTypes());
        if (methodId < 0 && method.getDeclaringClass() != primaryInterface) {
            methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    method.getDeclaringClass().getName(), method.getName(), method.getParameterTypes());
        }
        return methodId >= 0 && GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId);
    }

    record NarrowedCubismFacadeEntry(CubismFacade delegate, CubismFacade narrowed) {}

    private static final class FallbackCubismInvocationHandler implements InvocationHandler {

        private final Object delegate;
        private final Class<?> primaryInterface;
        private final Set<String> effectivePermissionIds;
        private final HandleCapabilityScope capabilityScope;

        private FallbackCubismInvocationHandler(
                final Object delegate,
                final Class<?> primaryInterface,
                final Set<String> effectivePermissionIds,
                final HandleCapabilityScope capabilityScope) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.primaryInterface = Objects.requireNonNull(primaryInterface, "primaryInterface");
            this.effectivePermissionIds = Objects.requireNonNull(effectivePermissionIds, "effectivePermissionIds");
            this.capabilityScope = capabilityScope;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "NarrowedCubismFallbackProxy[" + primaryInterface.getName() + "]";
                    default -> throw new IllegalStateException("Unexpected Object method: " + method);
                };
            }
            final int argCount = args == null ? 0 : args.length;
            final boolean readOnly = isGeneratedReadOnly(primaryInterface, method);
            final HandleCapabilityScope nextScope = GatewayPermissionPolicy.checkReceiverPermissions(
                    delegate, capabilityScope, method.getName(), argCount, readOnly, effectivePermissionIds, true);
            if (delegate instanceof OwProjectService
                    && "saveProjectAs".equals(method.getName())
                    && argCount == 1
                    && (args[0] instanceof UserFileHandle
                            || (method.getParameterCount() == 1
                                    && UserFileHandle.class.isAssignableFrom(method.getParameterTypes()[0])))) {
                GatewayPermissionPolicy.checkOwProjectSaveAsUserFileHandle(effectivePermissionIds);
            }
            try {
                final Object result = GatewayPermissionPrimitives.invokeDelegateMethod(delegate, method, args);
                return wrapFallbackResult(result, method.getReturnType(), effectivePermissionIds, nextScope);
            } catch (InvocationTargetException targetFailure) {
                final Throwable cause = targetFailure.getCause();
                FatalErrors.rethrowIfFatal(cause);
                throw cause;
            }
        }
    }
}
