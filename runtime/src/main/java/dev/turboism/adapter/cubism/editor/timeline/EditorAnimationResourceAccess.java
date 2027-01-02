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
                                                .animation()
                                                .resourceDataRename()
                                                .invoke(targetData, previousName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .animation()
                                                .resourceDataRename()
                                                .invoke(targetData, newName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .animation()
                                                .resourceDataRename()
                                                .invoke(targetData, newName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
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

    private record RelinkTarget(Object hostSceneDoc, Object resourceRef, boolean isLinkedModel) {}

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
        final RelinkTarget target = EditorHostThread.dispatch("Cubism animation resource relink lookup", () -> {
            core.requireResourceWriteAuthorization();
            core.requireCurrent();
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object targetData = findResourceDataByGuid(rootGroup, resourceGuid);
            final Object resourceRef =
                    core.handles().animation().resourceDataResourceRef().invoke(targetData);
            if (resourceRef == null
                    || !core.handles().animation().resourceFileClass().isInstance(resourceRef)) {
                throw new IllegalArgumentException(
                        "Animation resource entry is not file-backed and cannot be relinked: " + resourceGuid);
            }
            final boolean isLinkedModel =
                    core.handles().animation().resourceLinkedModelClass().isInstance(resourceRef);
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            return new RelinkTarget(hostSceneDoc, resourceRef, isLinkedModel);
        });
        final EditorAnimationModelReplacementService.PreparedCmo3File preparedCmo3 =
                target.isLinkedModel() ? EditorAnimationModelReplacementService.prepareCmo3File(resolvedPath) : null;
        final File newFile = preparedCmo3 != null ? preparedCmo3.file() : resolvedPath.toFile();
        return replacementService.relinkResourceAndReadOnEdt(
                target.hostSceneDoc(),
                animation,
                target.resourceRef(),
                newFile,
                target.isLinkedModel(),
                preparedCmo3,
                AnimationResourceLifecycleEvent.Operation.RELINK_RESOURCE,
                Optional.of(resourceGuid),
                () -> findProjectedEntry(readTreeOnHostThread(animation), resourceGuid));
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
                            final Object newGroup = core.handles()
                                    .animation()
                                    .newResourceGroupCreate()
                                    .construct(name);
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
                                                .animation()
                                                .resourceGroupRemoveEntry()
                                                .invoke(parentGroup, newGroup);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        final int safeIdx = Math.min(
                                                insertIndex,
                                                groupChildren(parentGroup).size());
                                        core.handles()
                                                .animation()
                                                .resourceGroupAddEntry()
                                                .invoke(parentGroup, newGroup, safeIdx);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .animation()
                                                .resourceGroupAddEntry()
                                                .invoke(parentGroup, newGroup, insertIndex);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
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
                                                .animation()
                                                .resourceGroupSetName()
                                                .invoke(targetGroup, previousName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .animation()
                                                .resourceGroupSetName()
                                                .invoke(targetGroup, newName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
                                    },
                                    () -> {
                                        core.handles()
                                                .animation()
                                                .resourceGroupSetName()
                                                .invoke(targetGroup, newName);
                                        core.handles()
                                                .animation()
                                                .resourceManagerUpdateMap()
                                                .invoke(resourceManager);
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
            final Object oldParent =
                    core.handles().animation().resourceEntryParent().invoke(entry);
            if (oldParent == null
                    || !core.handles().animation().resourceGroupClass().isInstance(oldParent)) {
                throw new IllegalStateException("Resource entry has no parent resource group: " + entryGuid);
            }
            final Object targetParent = (targetGroupGuid == null || targetGroupGuid.isBlank())
                    ? rootGroup
                    : findResourceGroupByGuid(rootGroup, targetGroupGuid);
            if (core.handles().animation().resourceGroupClass().isInstance(entry)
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
                                        .animation()
                                        .resourceGroupRemoveEntry()
                                        .invoke(targetParent, entry);
                                final int restoreIdx = Math.min(
                                        oldIndex, groupChildren(oldParent).size());
                                core.handles()
                                        .animation()
                                        .resourceGroupAddEntry()
                                        .invoke(oldParent, entry, restoreIdx);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceGroupRemoveEntry()
                                        .invoke(oldParent, entry);
                                final int applyIdx = Math.min(
                                        effectiveIndex,
                                        groupChildren(targetParent).size());
                                core.handles()
                                        .animation()
                                        .resourceGroupAddEntry()
                                        .invoke(targetParent, entry, applyIdx);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceGroupRemoveEntry()
                                        .invoke(oldParent, entry);
                                final int applyIdx = Math.min(
                                        effectiveIndex,
                                        groupChildren(targetParent).size());
                                core.handles()
                                        .animation()
                                        .resourceGroupAddEntry()
                                        .invoke(targetParent, entry, applyIdx);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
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
            final Object oldParent =
                    core.handles().animation().resourceEntryParent().invoke(targetGroup);
            if (oldParent == null
                    || !core.handles().animation().resourceGroupClass().isInstance(oldParent)) {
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
                                        .animation()
                                        .resourceGroupAddEntry()
                                        .invoke(oldParent, targetGroup, restoreIdx);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceGroupRemoveEntry()
                                        .invoke(oldParent, targetGroup);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceGroupRemoveEntry()
                                        .invoke(oldParent, targetGroup);
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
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
            if (core.handles().animation().resourceGroupClass().isInstance(child)) {
                childGroupGuids.add(entryGuid(child));
                childGroups.add(child);
            } else if (core.handles().animation().resourceDataClass().isInstance(child)) {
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
        final String name =
                nonNullString(core.handles().animation().resourceDataName().invoke(data));
        final String rawCustom = nullableString(
                core.handles().animation().resourceDataCustomName().invoke(data));
        final Optional<String> customName =
                rawCustom == null || rawCustom.isBlank() ? Optional.empty() : Optional.of(rawCustom);
        final Object ref = core.handles().animation().resourceDataResourceRef().invoke(data);
        final AnimationResourceKind kind = classifyResourceKind(ref);
        final Optional<String> sourcePath = resolveSourcePath(data, ref);
        final boolean dataValid = Boolean.TRUE.equals(
                core.handles().animation().resourceDataIsValid().invoke(data));
        final boolean refValid = ref == null
                ? dataValid
                : Boolean.TRUE.equals(
                        core.handles().animation().resourceRefIsValid().invoke(ref));
        final boolean refAvailable = ref == null
                ? dataValid
                : Boolean.TRUE.equals(
                        core.handles().animation().resourceRefIsAvailable().invoke(ref));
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
        if (core.handles().animation().resourceLinkedModelClass().isInstance(ref)) {
            return AnimationResourceKind.MODEL;
        }
        if (core.handles().animation().resourceLinkedMoc3Class().isInstance(ref)) {
            return AnimationResourceKind.MOC3;
        }
        if (core.handles().animation().resourceLinkedSoundClass().isInstance(ref)) {
            return AnimationResourceKind.SOUND;
        }
        if (core.handles().animation().resourceLinkedImageClass().isInstance(ref)) {
            return AnimationResourceKind.IMAGE;
        }
        if (core.handles().animation().resourceLinkedGuideImagesClass().isInstance(ref)) {
            return AnimationResourceKind.GUIDE_IMAGES;
        }
        if (core.handles().animation().resourceLinkedQtCloneClass().isInstance(ref)) {
            return AnimationResourceKind.QT_CLONE;
        }
        return AnimationResourceKind.OTHER;
    }

    private Optional<String> resolveSourcePath(final Object data, final Object ref) {
        if (ref != null) {
            final Object rawFile =
                    core.handles().animation().resourceRefSrcFile().invoke(ref);
            if (rawFile instanceof File file) {
                final String path = file.getPath();
                if (path != null && !path.isBlank()) {
                    return Optional.of(path);
                }
            }
        }
        final String rawPath =
                nullableString(core.handles().animation().resourceDataPath().invoke(data));
        return rawPath == null || rawPath.isBlank() ? Optional.empty() : Optional.of(rawPath);
    }

    private List<AnimationResourceTrackRef> resolveReferencingTracks(
            final Object ref, final Map<Object, AnimationResourceTrackRef> trackIndex) {
        if (ref == null || trackIndex.isEmpty()) {
            return List.of();
        }
        final Object rawUsers = core.handles().animation().resourceRefUsers().invoke(ref);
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
        final List<?> scenes =
                core.list(core.handles().animation().animationScenes().invoke(animation), "Editor animation scenes");
        for (Object scene : scenes) {
            final String sceneGuid =
                    guidText(core.handles().animation().sceneSourceGuid().invoke(scene));
            final String sceneName = nonNullString(
                    core.handles().animation().sceneSourceSceneName().invoke(scene));
            final Object rootTrack =
                    core.handles().animation().sceneSourceRootTrack().invoke(scene);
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
        final String trackGuid =
                guidText(core.handles().animation().trackSourceGuid().invoke(track));
        final String trackName =
                nonNullString(core.handles().animation().trackSourceName().invoke(track));
        index.put(track, new AnimationResourceTrackRef(sceneGuid, sceneName, trackGuid, trackName));
        if (core.handles().animation().trackGroupClass().isInstance(track)) {
            final List<?> children = core.list(
                    core.handles().animation().trackGroupChildren().invoke(track), "Editor animation track children");
            for (Object child : children) {
                indexTracks(child, sceneGuid, sceneName, index, depth + 1);
            }
        }
    }

    // ------------------------------------------------------------------
    // lookup & utility helpers
    // ------------------------------------------------------------------

    private Object resourceManager(final Object animation) {
        final Object manager =
                core.handles().animation().animationResourceManager().invoke(animation);
        core.requireInstance(
                "cubism.editor-model.resource-manager.class",
                manager,
                "Editor animation resource manager is unavailable.");
        return manager;
    }

    private Object rootGroup(final Object resourceManager) {
        final Object root =
                core.handles().animation().resourceManagerRootGroup().invoke(resourceManager);
        core.requireInstance(
                "cubism.editor-model.resource-group.class",
                root,
                "Editor animation resource root group is unavailable.");
        return root;
    }

    private List<?> groupChildren(final Object group) {
        return core.list(
                core.handles().animation().resourceGroupChildren().invoke(group),
                "Editor animation resource group children");
    }

    private Object findResourceDataByGuid(final Object rootGroup, final String guid) {
        final Object entry = findAnyEntryByGuid(rootGroup, guid);
        if (!core.handles().animation().resourceDataClass().isInstance(entry)) {
            throw new IllegalArgumentException("GUID does not identify a resource entry: " + guid);
        }
        return entry;
    }

    private Object findResourceGroupByGuid(final Object rootGroup, final String guid) {
        final Object entry = findAnyEntryByGuid(rootGroup, guid);
        if (!core.handles().animation().resourceGroupClass().isInstance(entry)) {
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
        if (core.handles().animation().resourceGroupClass().isInstance(candidate)) {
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
            if (core.handles().animation().resourceGroupClass().isInstance(child)
                    && containsDescendant(child, target, visited, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private String entryGuid(final Object entry) {
        final Object rawGuid = core.handles().animation().resourceEntryGuid().invoke(entry);
        return guidText(rawGuid);
    }

    private String groupName(final Object group) {
        return nonNullString(core.handles().animation().resourceGroupName().invoke(group));
    }

    private String effectiveResourceName(final Object resourceData) {
        final String custom = nullableString(
                core.handles().animation().resourceDataCustomName().invoke(resourceData));
        if (custom != null && !custom.isBlank()) {
            return custom;
        }
        return nonNullString(core.handles().animation().resourceDataName().invoke(resourceData));
    }

    private String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = core.handles().animation().guidValue().invoke(rawGuid);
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
