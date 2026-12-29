package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceKind;
import dev.turboism.sdk.cubism.model.AnimationResourceTrackRef;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Verified read-only resource tree projection and undo-protected resource/group mutation helper for
 * {@link EditorAnimationTimelineAccess}.
 *
 * <p>Tree traversal intentionally uses {@code CResourceGroup#getChildren()} recursively across all
 * 21 reviewed Cubism Editor releases (5.0.00 through 5.3.05) instead of the 5.3.00+
 * {@code CResourceGroup#getDescendant(boolean)} helper.</p>
 */
final class EditorAnimationResourceAccess {

    private static final int MAX_GROUP_DEPTH = 64;
    private static final int MAX_TRACK_DEPTH = 64;

    private final EditorTimelineAccessCore core;
    private final AnimationResourceLifecycleEvents lifecycleEvents;
    private final EditorAnimationModelReplacementService replacementService;

    EditorAnimationResourceAccess(final EditorTimelineAccessCore core) {
        this(core, null);
    }

    EditorAnimationResourceAccess(
            final EditorTimelineAccessCore core, final AnimationResourceLifecycleEvents lifecycleEvents) {
        this.core = Objects.requireNonNull(core, "core");
        this.lifecycleEvents = lifecycleEvents;
        this.replacementService = new EditorAnimationModelReplacementService(this.core, lifecycleEvents);
    }

    AnimationResourceTree resources(final Object animation) {
        return EditorHostThread.dispatch("Cubism animation resource tree read", () -> {
            core.requireResourceReadAuthorization();
            core.requireCurrent();
            return readTreeOnHostThread(animation);
        });
    }

    AnimationResourceEntry renameResource(
            final Object fileContent, final Object animation, final String resourceGuid, final String newName) {
        if (resourceGuid == null || resourceGuid.isBlank()) {
            throw new IllegalArgumentException("resourceGuid must be non-blank");
        }
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("newName must be non-blank");
        }
        return EditorHostThread.dispatch("Cubism animation resource rename", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object targetData = findResourceDataByGuid(rootGroup, resourceGuid);
            final String previousName = effectiveResourceName(targetData);
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final AnimationResourceLifecycleEvent.Operation operation =
                    AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE;
            final Optional<String> entryGuidOpt = Optional.of(resourceGuid);
            final Optional<String> targetNameOpt = Optional.of(newName);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    entryGuidOpt,
                    Optional.empty(),
                    targetNameOpt,
                    "Turboism: Rename Animation Resource");
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.before(operation, entryGuidOpt, Optional.empty(), targetNameOpt);
                        }
                        boolean succeeded = false;
                        try {
                            core.writeWithLambdaUndo(
                                    hostSceneDoc,
                                    resourceManager,
                                    "Turboism: Rename Animation Resource",
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-data.rename",
                                                        targetData,
                                                        previousName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-data.rename",
                                                        targetData,
                                                        newName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-data.rename",
                                                        targetData,
                                                        newName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> newName.equals(effectiveResourceName(targetData)));
                            final AnimationResourceEntry result =
                                    findProjectedEntry(readTreeOnHostThread(animation), resourceGuid);
                            if (lifecycleEvents != null) {
                                lifecycleEvents.on(operation, entryGuidOpt, Optional.empty(), targetNameOpt);
                            }
                            succeeded = true;
                            return result;
                        } finally {
                            if (lifecycleEvents != null) {
                                lifecycleEvents.after(
                                        operation, entryGuidOpt, Optional.empty(), targetNameOpt, succeeded);
                            }
                        }
                    },
                    ignored -> true);
        });
    }

    AnimationResourceEntry relinkResource(
            final Object fileContent, final Object animation, final String resourceGuid, final UserFileHandle file) {
        if (resourceGuid == null || resourceGuid.isBlank()) {
            throw new IllegalArgumentException("resourceGuid must be non-blank");
        }
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        if (file.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("file grant must be active");
        }
        if (file.mode() != UserFileMode.READ) {
            throw new IllegalArgumentException("file grant mode must be READ");
        }
        final Path resolvedPath = EditorTrackAssetGrantBridge.resolveReadFile(file)
                .toAbsolutePath()
                .normalize();
        if (!Files.exists(resolvedPath)) {
            throw new IllegalArgumentException(
                    "Replacement resource file does not exist: " + resolvedPath.getFileName());
        }
        final File newFile = resolvedPath.toFile();
        return EditorHostThread.dispatch("Cubism animation resource relink", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object targetData = findResourceDataByGuid(rootGroup, resourceGuid);
            final Object resourceRef =
                    core.handles().invoke("cubism.editor-model.resource-data.resource-ref", targetData);
            if (resourceRef == null
                    || !core.handles().isInstance("cubism.editor-model.resource-file.class", resourceRef)) {
                throw new IllegalArgumentException(
                        "Animation resource entry is not file-backed and cannot be relinked: " + resourceGuid);
            }
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            replacementService.relinkResource(
                    hostSceneDoc,
                    animation,
                    resourceRef,
                    newFile,
                    false,
                    AnimationResourceLifecycleEvent.Operation.RELINK_RESOURCE,
                    Optional.of(resourceGuid));
            return findProjectedEntry(readTreeOnHostThread(animation), resourceGuid);
        });
    }

    AnimationResourceGroup createResourceGroup(
            final Object fileContent,
            final Object animation,
            final String parentGroupGuid,
            final String name,
            final int index) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must be non-blank");
        }
        if (index < -1) {
            throw new IllegalArgumentException("index must be >= -1");
        }
        return EditorHostThread.dispatch("Cubism animation resource group creation", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object parentGroup = (parentGroupGuid == null || parentGroupGuid.isBlank())
                    ? rootGroup
                    : findResourceGroupByGuid(rootGroup, parentGroupGuid);
            final AnimationResourceLifecycleEvent.Operation operation =
                    AnimationResourceLifecycleEvent.Operation.CREATE_GROUP;
            final Optional<String> targetGroupOpt = AnimationResourceLifecycleEvents.nonBlankOptional(parentGroupGuid);
            final Optional<String> targetNameOpt = Optional.of(name);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    Optional.empty(),
                    targetGroupOpt,
                    targetNameOpt,
                    "Turboism: Create Animation Resource Group");
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.before(operation, Optional.empty(), targetGroupOpt, targetNameOpt);
                        }
                        boolean succeeded = false;
                        Optional<String> createdGuidOpt = Optional.empty();
                        try {
                            final Object newGroup =
                                    core.handles().construct("cubism.editor-model.resource-group.create", name);
                            final List<?> existingChildren = groupChildren(parentGroup);
                            final int insertIndex =
                                    index < 0 || index > existingChildren.size() ? existingChildren.size() : index;
                            final Object hostSceneDoc = core.anySceneDocument(fileContent);
                            core.writeWithLambdaUndo(
                                    hostSceneDoc,
                                    resourceManager,
                                    "Turboism: Create Animation Resource Group",
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.remove-entry",
                                                        parentGroup,
                                                        newGroup);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        final int safeIdx = Math.min(
                                                insertIndex,
                                                groupChildren(parentGroup).size());
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.add-entry",
                                                        parentGroup,
                                                        newGroup,
                                                        safeIdx);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.add-entry",
                                                        parentGroup,
                                                        newGroup,
                                                        insertIndex);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> groupChildren(parentGroup).contains(newGroup));
                            final String newGuid = entryGuid(newGroup);
                            createdGuidOpt = AnimationResourceLifecycleEvents.nonBlankOptional(newGuid);
                            final AnimationResourceGroup result =
                                    findProjectedGroup(readTreeOnHostThread(animation), newGuid);
                            if (lifecycleEvents != null) {
                                lifecycleEvents.on(operation, createdGuidOpt, targetGroupOpt, targetNameOpt);
                            }
                            succeeded = true;
                            return result;
                        } finally {
                            if (lifecycleEvents != null) {
                                lifecycleEvents.after(
                                        operation, createdGuidOpt, targetGroupOpt, targetNameOpt, succeeded);
                            }
                        }
                    },
                    ignored -> true);
        });
    }

    AnimationResourceGroup renameResourceGroup(
            final Object fileContent, final Object animation, final String groupGuid, final String newName) {
        if (groupGuid == null || groupGuid.isBlank()) {
            throw new IllegalArgumentException("groupGuid must be non-blank");
        }
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("newName must be non-blank");
        }
        return EditorHostThread.dispatch("Cubism animation resource group rename", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object targetGroup = findResourceGroupByGuid(rootGroup, groupGuid);
            final String previousName = groupName(targetGroup);
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final AnimationResourceLifecycleEvent.Operation operation =
                    AnimationResourceLifecycleEvent.Operation.RENAME_GROUP;
            final Optional<String> entryGuidOpt = Optional.of(groupGuid);
            final Optional<String> targetNameOpt = Optional.of(newName);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    entryGuidOpt,
                    Optional.empty(),
                    targetNameOpt,
                    "Turboism: Rename Animation Resource Group");
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.before(operation, entryGuidOpt, Optional.empty(), targetNameOpt);
                        }
                        boolean succeeded = false;
                        try {
                            core.writeWithLambdaUndo(
                                    hostSceneDoc,
                                    resourceManager,
                                    "Turboism: Rename Animation Resource Group",
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.set-name",
                                                        targetGroup,
                                                        previousName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.set-name",
                                                        targetGroup,
                                                        newName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-group.set-name",
                                                        targetGroup,
                                                        newName);
                                        core.handles()
                                                .invoke(
                                                        "cubism.editor-model.resource-manager.update-map",
                                                        resourceManager);
                                    },
                                    () -> newName.equals(groupName(targetGroup)));
                            final AnimationResourceGroup result =
                                    findProjectedGroup(readTreeOnHostThread(animation), groupGuid);
                            if (lifecycleEvents != null) {
                                lifecycleEvents.on(operation, entryGuidOpt, Optional.empty(), targetNameOpt);
                            }
                            succeeded = true;
                            return result;
                        } finally {
                            if (lifecycleEvents != null) {
                                lifecycleEvents.after(
                                        operation, entryGuidOpt, Optional.empty(), targetNameOpt, succeeded);
                            }
                        }
                    },
                    ignored -> true);
        });
    }

    void moveResourceEntry(
            final Object fileContent,
            final Object animation,
            final String entryGuid,
            final String targetGroupGuid,
            final int index) {
        if (entryGuid == null || entryGuid.isBlank()) {
            throw new IllegalArgumentException("entryGuid must be non-blank");
        }
        if (index < -1) {
            throw new IllegalArgumentException("index must be >= -1");
        }
        EditorHostThread.dispatch("Cubism animation resource entry move", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object entry = findAnyEntryByGuid(rootGroup, entryGuid);
            if (entry == rootGroup) {
                throw new IllegalArgumentException("Cannot move the root resource group.");
            }
            final Object oldParent = core.handles().invoke("cubism.editor-model.resource-entry.parent", entry);
            if (oldParent == null
                    || !core.handles().isInstance("cubism.editor-model.resource-group.class", oldParent)) {
                throw new IllegalStateException("Resource entry has no parent resource group: " + entryGuid);
            }
            final Object targetParent = (targetGroupGuid == null || targetGroupGuid.isBlank())
                    ? rootGroup
                    : findResourceGroupByGuid(rootGroup, targetGroupGuid);
            if (core.handles().isInstance("cubism.editor-model.resource-group.class", entry)
                    && isSameOrDescendant(entry, targetParent)) {
                throw new IllegalArgumentException(
                        "Cannot move a resource group into itself or one of its descendants: " + entryGuid);
            }
            final List<?> oldChildren = groupChildren(oldParent);
            final int oldIndex = oldChildren.indexOf(entry);
            if (oldIndex < 0) {
                throw new IllegalStateException("Resource entry is missing from its parent group: " + entryGuid);
            }
            final int targetSizeAfterRemoval = oldParent == targetParent
                    ? oldChildren.size() - 1
                    : groupChildren(targetParent).size();
            final int effectiveIndex = index < 0 || index > targetSizeAfterRemoval ? targetSizeAfterRemoval : index;
            if (oldParent == targetParent && oldIndex == effectiveIndex) {
                return null;
            }
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final AnimationResourceLifecycleEvent.Operation operation =
                    AnimationResourceLifecycleEvent.Operation.MOVE_ENTRY;
            final Optional<String> entryGuidOpt = Optional.of(entryGuid);
            final Optional<String> targetGroupOpt = AnimationResourceLifecycleEvents.nonBlankOptional(targetGroupGuid);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    entryGuidOpt,
                    targetGroupOpt,
                    Optional.empty(),
                    "Turboism: Move Animation Resource Entry");
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (lifecycleEvents != null) {
                    lifecycleEvents.before(operation, entryGuidOpt, targetGroupOpt, Optional.empty());
                }
                boolean succeeded = false;
                try {
                    core.writeWithLambdaUndo(
                            hostSceneDoc,
                            resourceManager,
                            "Turboism: Move Animation Resource Entry",
                            () -> {
                                core.handles()
                                        .invoke("cubism.editor-model.resource-group.remove-entry", targetParent, entry);
                                final int restoreIdx = Math.min(
                                        oldIndex, groupChildren(oldParent).size());
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.add-entry",
                                                oldParent,
                                                entry,
                                                restoreIdx);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .invoke("cubism.editor-model.resource-group.remove-entry", oldParent, entry);
                                final int applyIdx = Math.min(
                                        effectiveIndex,
                                        groupChildren(targetParent).size());
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.add-entry",
                                                targetParent,
                                                entry,
                                                applyIdx);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .invoke("cubism.editor-model.resource-group.remove-entry", oldParent, entry);
                                final int applyIdx = Math.min(
                                        effectiveIndex,
                                        groupChildren(targetParent).size());
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.add-entry",
                                                targetParent,
                                                entry,
                                                applyIdx);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> groupChildren(targetParent).contains(entry));
                    if (lifecycleEvents != null) {
                        lifecycleEvents.on(operation, entryGuidOpt, targetGroupOpt, Optional.empty());
                    }
                    succeeded = true;
                } finally {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.after(operation, entryGuidOpt, targetGroupOpt, Optional.empty(), succeeded);
                    }
                }
            });
            return null;
        });
    }

    void removeResourceGroup(final Object fileContent, final Object animation, final String groupGuid) {
        if (groupGuid == null || groupGuid.isBlank()) {
            throw new IllegalArgumentException("groupGuid must be non-blank");
        }
        EditorHostThread.dispatch("Cubism animation resource group removal", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object targetGroup = findResourceGroupByGuid(rootGroup, groupGuid);
            if (targetGroup == rootGroup) {
                throw new IllegalArgumentException("Cannot remove the root resource group.");
            }
            if (!groupChildren(targetGroup).isEmpty()) {
                throw new IllegalStateException("Cannot remove a non-empty animation resource group: " + groupGuid);
            }
            final Object oldParent = core.handles().invoke("cubism.editor-model.resource-entry.parent", targetGroup);
            if (oldParent == null
                    || !core.handles().isInstance("cubism.editor-model.resource-group.class", oldParent)) {
                throw new IllegalStateException("Resource group has no parent group: " + groupGuid);
            }
            final int oldIndex = groupChildren(oldParent).indexOf(targetGroup);
            if (oldIndex < 0) {
                throw new IllegalStateException("Resource group is missing from its parent group: " + groupGuid);
            }
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final AnimationResourceLifecycleEvent.Operation operation =
                    AnimationResourceLifecycleEvent.Operation.REMOVE_GROUP;
            final Optional<String> entryGuidOpt = Optional.of(groupGuid);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    entryGuidOpt,
                    Optional.empty(),
                    Optional.empty(),
                    "Turboism: Remove Animation Resource Group");
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (lifecycleEvents != null) {
                    lifecycleEvents.before(operation, entryGuidOpt, Optional.empty(), Optional.empty());
                }
                boolean succeeded = false;
                try {
                    core.writeWithLambdaUndo(
                            hostSceneDoc,
                            resourceManager,
                            "Turboism: Remove Animation Resource Group",
                            () -> {
                                final int restoreIdx = Math.min(
                                        oldIndex, groupChildren(oldParent).size());
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.add-entry",
                                                oldParent,
                                                targetGroup,
                                                restoreIdx);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.remove-entry",
                                                oldParent,
                                                targetGroup);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .invoke(
                                                "cubism.editor-model.resource-group.remove-entry",
                                                oldParent,
                                                targetGroup);
                                core.handles()
                                        .invoke("cubism.editor-model.resource-manager.update-map", resourceManager);
                            },
                            () -> !groupChildren(oldParent).contains(targetGroup));
                    if (lifecycleEvents != null) {
                        lifecycleEvents.on(operation, entryGuidOpt, Optional.empty(), Optional.empty());
                    }
                    succeeded = true;
                } finally {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.after(operation, entryGuidOpt, Optional.empty(), Optional.empty(), succeeded);
                    }
                }
            });
            return null;
        });
    }

    // ------------------------------------------------------------------
    // host tree traversal (strictly recursive CResourceGroup#getChildren)
    // ------------------------------------------------------------------

    private AnimationResourceTree readTreeOnHostThread(final Object animation) {
        final Object resourceManager = resourceManager(animation);
        final Object rootGroup = rootGroup(resourceManager);
        final Map<Object, AnimationResourceTrackRef> trackIndex = indexSceneTracks(animation);
        final List<AnimationResourceGroup> groups = new ArrayList<>();
        final List<AnimationResourceEntry> entries = new ArrayList<>();
        final List<AnimationResourceEntry> brokenEntries = new ArrayList<>();
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        traverseGroup(rootGroup, Optional.empty(), trackIndex, groups, entries, brokenEntries, visited, 0);
        return new AnimationResourceTree(Optional.of(entryGuid(rootGroup)), groups, entries, brokenEntries);
    }

    private void traverseGroup(
            final Object group,
            final Optional<String> parentGuid,
            final Map<Object, AnimationResourceTrackRef> trackIndex,
            final List<AnimationResourceGroup> groups,
            final List<AnimationResourceEntry> entries,
            final List<AnimationResourceEntry> brokenEntries,
            final Set<Object> visited,
            final int depth) {
        if (group == null || depth > MAX_GROUP_DEPTH || !visited.add(group)) {
            return;
        }
        final String groupGuid = entryGuid(group);
        final String name = groupName(group);
        final List<String> childEntryGuids = new ArrayList<>();
        final List<String> childGroupGuids = new ArrayList<>();
        final List<Object> childGroups = new ArrayList<>();
        final List<Object> childEntries = new ArrayList<>();
        for (Object child : groupChildren(group)) {
            if (child == null) {
                continue;
            }
            if (core.handles().isInstance("cubism.editor-model.resource-group.class", child)) {
                childGroupGuids.add(entryGuid(child));
                childGroups.add(child);
            } else if (core.handles().isInstance("cubism.editor-model.resource-data.class", child)) {
                childEntryGuids.add(entryGuid(child));
                childEntries.add(child);
            }
        }
        groups.add(new AnimationResourceGroup(groupGuid, name, parentGuid, childEntryGuids, childGroupGuids));
        final Optional<String> currentGroupGuid = Optional.of(groupGuid);
        for (Object data : childEntries) {
            final AnimationResourceEntry projected = projectResourceData(data, currentGroupGuid, trackIndex);
            entries.add(projected);
            if (projected.isBroken()) {
                brokenEntries.add(projected);
            }
        }
        for (Object childGroup : childGroups) {
            traverseGroup(childGroup, currentGroupGuid, trackIndex, groups, entries, brokenEntries, visited, depth + 1);
        }
    }

    private AnimationResourceEntry projectResourceData(
            final Object data,
            final Optional<String> parentGroupGuid,
            final Map<Object, AnimationResourceTrackRef> trackIndex) {
        final String guid = entryGuid(data);
        final String name = nonNullString(core.handles().invoke("cubism.editor-model.resource-data.name", data));
        final String rawCustom =
                nullableString(core.handles().invoke("cubism.editor-model.resource-data.custom-name", data));
        final Optional<String> customName =
                rawCustom == null || rawCustom.isBlank() ? Optional.empty() : Optional.of(rawCustom);
        final Object ref = core.handles().invoke("cubism.editor-model.resource-data.resource-ref", data);
        final AnimationResourceKind kind = classifyResourceKind(ref);
        final Optional<String> sourcePath = resolveSourcePath(data, ref);
        final boolean dataValid =
                Boolean.TRUE.equals(core.handles().invoke("cubism.editor-model.resource-data.is-valid", data));
        final boolean refValid = ref == null
                ? dataValid
                : Boolean.TRUE.equals(core.handles().invoke("cubism.editor-model.resource-ref.is-valid", ref));
        final boolean refAvailable = ref == null
                ? dataValid
                : Boolean.TRUE.equals(core.handles().invoke("cubism.editor-model.resource-ref.is-available", ref));
        final List<AnimationResourceTrackRef> referencingTracks = resolveReferencingTracks(ref, trackIndex);
        return new AnimationResourceEntry(
                guid,
                name,
                customName,
                parentGroupGuid,
                kind,
                sourcePath,
                dataValid && refValid,
                refAvailable,
                referencingTracks);
    }

    private AnimationResourceKind classifyResourceKind(final Object ref) {
        if (ref == null) {
            return AnimationResourceKind.OTHER;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-model.class", ref)) {
            return AnimationResourceKind.MODEL;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-moc3.class", ref)) {
            return AnimationResourceKind.MOC3;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-sound.class", ref)) {
            return AnimationResourceKind.SOUND;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-image.class", ref)) {
            return AnimationResourceKind.IMAGE;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-guide-images.class", ref)) {
            return AnimationResourceKind.GUIDE_IMAGES;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-linked-qt-clone.class", ref)) {
            return AnimationResourceKind.QT_CLONE;
        }
        return AnimationResourceKind.OTHER;
    }

    private Optional<String> resolveSourcePath(final Object data, final Object ref) {
        if (ref != null) {
            final Object rawFile = core.handles().invoke("cubism.editor-model.resource-ref.src-file", ref);
            if (rawFile instanceof File file) {
                final String path = file.getPath();
                if (path != null && !path.isBlank()) {
                    return Optional.of(path);
                }
            }
        }
        final String rawPath = nullableString(core.handles().invoke("cubism.editor-model.resource-data.path", data));
        return rawPath == null || rawPath.isBlank() ? Optional.empty() : Optional.of(rawPath);
    }

    private List<AnimationResourceTrackRef> resolveReferencingTracks(
            final Object ref, final Map<Object, AnimationResourceTrackRef> trackIndex) {
        if (ref == null || trackIndex.isEmpty()) {
            return List.of();
        }
        final Object rawUsers = core.handles().invoke("cubism.editor-model.resource-ref.users", ref);
        if (!(rawUsers instanceof Collection<?> users) || users.isEmpty()) {
            return List.of();
        }
        final List<AnimationResourceTrackRef> refs = new ArrayList<>();
        final Set<String> seenTrackGuids = new java.util.HashSet<>();
        for (Object user : users) {
            final AnimationResourceTrackRef trackRef = trackIndex.get(user);
            if (trackRef != null && seenTrackGuids.add(trackRef.sceneGuid() + ":" + trackRef.trackGuid())) {
                refs.add(trackRef);
            }
        }
        return refs;
    }

    private Map<Object, AnimationResourceTrackRef> indexSceneTracks(final Object animation) {
        final Map<Object, AnimationResourceTrackRef> index = new IdentityHashMap<>();
        final List<?> scenes = core.list(
                core.handles().invoke("cubism.editor-model.animation.scenes", animation), "Editor animation scenes");
        for (Object scene : scenes) {
            final String sceneGuid = guidText(core.handles().invoke("cubism.editor-model.scene-source.guid", scene));
            final String sceneName =
                    nonNullString(core.handles().invoke("cubism.editor-model.scene-source.scene-name", scene));
            final Object rootTrack = core.handles().invoke("cubism.editor-model.scene-source.root-track", scene);
            indexTracks(rootTrack, sceneGuid, sceneName, index, 0);
        }
        return index;
    }

    private void indexTracks(
            final Object track,
            final String sceneGuid,
            final String sceneName,
            final Map<Object, AnimationResourceTrackRef> index,
            final int depth) {
        if (track == null || depth > MAX_TRACK_DEPTH || index.containsKey(track)) {
            return;
        }
        final String trackGuid = guidText(core.handles().invoke("cubism.editor-model.track-source.guid", track));
        final String trackName = nonNullString(core.handles().invoke("cubism.editor-model.track-source.name", track));
        index.put(track, new AnimationResourceTrackRef(sceneGuid, sceneName, trackGuid, trackName));
        if (core.handles().isInstance("cubism.editor-model.track-group.class", track)) {
            final List<?> children = core.list(
                    core.handles().invoke("cubism.editor-model.track-group.children", track),
                    "Editor animation track children");
            for (Object child : children) {
                indexTracks(child, sceneGuid, sceneName, index, depth + 1);
            }
        }
    }

    // ------------------------------------------------------------------
    // lookup & utility helpers
    // ------------------------------------------------------------------

    private Object resourceManager(final Object animation) {
        final Object manager = core.handles().invoke("cubism.editor-model.animation.resource-manager", animation);
        core.requireInstance(
                "cubism.editor-model.resource-manager.class",
                manager,
                "Editor animation resource manager is unavailable.");
        return manager;
    }

    private Object rootGroup(final Object resourceManager) {
        final Object root = core.handles().invoke("cubism.editor-model.resource-manager.root-group", resourceManager);
        core.requireInstance(
                "cubism.editor-model.resource-group.class",
                root,
                "Editor animation resource root group is unavailable.");
        return root;
    }

    private List<?> groupChildren(final Object group) {
        return core.list(
                core.handles().invoke("cubism.editor-model.resource-group.children", group),
                "Editor animation resource group children");
    }

    private Object findResourceDataByGuid(final Object rootGroup, final String guid) {
        final Object entry = findAnyEntryByGuid(rootGroup, guid);
        if (!core.handles().isInstance("cubism.editor-model.resource-data.class", entry)) {
            throw new IllegalArgumentException("GUID does not identify a resource entry: " + guid);
        }
        return entry;
    }

    private Object findResourceGroupByGuid(final Object rootGroup, final String guid) {
        final Object entry = findAnyEntryByGuid(rootGroup, guid);
        if (!core.handles().isInstance("cubism.editor-model.resource-group.class", entry)) {
            throw new IllegalArgumentException("GUID does not identify a resource group: " + guid);
        }
        return entry;
    }

    private Object findAnyEntryByGuid(final Object rootGroup, final String guid) {
        final Object found = searchEntryByGuid(rootGroup, guid, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
        if (found == null) {
            throw new IllegalArgumentException("Animation resource or group not found: " + guid);
        }
        return found;
    }

    private Object searchEntryByGuid(
            final Object candidate, final String guid, final Set<Object> visited, final int depth) {
        if (candidate == null || depth > MAX_GROUP_DEPTH || !visited.add(candidate)) {
            return null;
        }
        if (guid.equals(entryGuid(candidate))) {
            return candidate;
        }
        if (core.handles().isInstance("cubism.editor-model.resource-group.class", candidate)) {
            for (Object child : groupChildren(candidate)) {
                final Object match = searchEntryByGuid(child, guid, visited, depth + 1);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private boolean isSameOrDescendant(final Object ancestorGroup, final Object candidate) {
        if (ancestorGroup == candidate) {
            return true;
        }
        return containsDescendant(ancestorGroup, candidate, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
    }

    private boolean containsDescendant(
            final Object group, final Object target, final Set<Object> visited, final int depth) {
        if (group == null || depth > MAX_GROUP_DEPTH || !visited.add(group)) {
            return false;
        }
        for (Object child : groupChildren(group)) {
            if (child == target) {
                return true;
            }
            if (core.handles().isInstance("cubism.editor-model.resource-group.class", child)
                    && containsDescendant(child, target, visited, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private String entryGuid(final Object entry) {
        final Object rawGuid = core.handles().invoke("cubism.editor-model.resource-entry.guid", entry);
        return guidText(rawGuid);
    }

    private String groupName(final Object group) {
        return nonNullString(core.handles().invoke("cubism.editor-model.resource-group.name", group));
    }

    private String effectiveResourceName(final Object resourceData) {
        final String custom =
                nullableString(core.handles().invoke("cubism.editor-model.resource-data.custom-name", resourceData));
        if (custom != null && !custom.isBlank()) {
            return custom;
        }
        return nonNullString(core.handles().invoke("cubism.editor-model.resource-data.name", resourceData));
    }

    private String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = core.handles().invoke("cubism.editor-model.guid.value", rawGuid);
        return value == null ? "" : value.toString();
    }

    private static String nonNullString(final Object raw) {
        return raw == null ? "" : raw.toString();
    }

    private static String nullableString(final Object raw) {
        return raw == null ? null : raw.toString();
    }

    private static AnimationResourceEntry findProjectedEntry(final AnimationResourceTree tree, final String guid) {
        for (AnimationResourceEntry entry : tree.entries()) {
            if (guid.equals(entry.guid())) {
                return entry;
            }
        }
        throw new IllegalStateException("Updated animation resource entry not found in tree: " + guid);
    }

    private static AnimationResourceGroup findProjectedGroup(final AnimationResourceTree tree, final String guid) {
        for (AnimationResourceGroup group : tree.groups()) {
            if (guid.equals(group.guid())) {
                return group;
            }
        }
        throw new IllegalStateException("Updated animation resource group not found in tree: " + guid);
    }
}
