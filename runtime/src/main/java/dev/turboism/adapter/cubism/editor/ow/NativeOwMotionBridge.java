package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Dual-generation runtime bridge for {@link OwMotionService} backed by
 * {@link OwViewerSessionKernel} and {@link OwMotionHostProfile}.
 */
public final class NativeOwMotionBridge implements OwMotionService {

    private static final String SERVICE_NAME = "owMotions";
    private static final String OP_LIST_GROUPS = "owMotions.listGroups";
    private static final String OP_LIST = "owMotions.list";
    private static final String OP_GET = "owMotions.get";
    private static final String OP_IMPORT = "owMotions.import";
    private static final String OP_ASSIGN_GROUP = "owMotions.assignGroup";
    private static final String OP_UPDATE = "owMotions.update";
    private static final String OP_BIND_AUDIO = "owMotions.bindAudio";
    private static final String OP_CLEAR_AUDIO = "owMotions.clearAudio";
    private static final String OP_DELETE = "owMotions.delete";
    private static final String OP_PREVIEW_PLAY = "owMotions.previewPlay";
    private static final String OP_PREVIEW_STOP = "owMotions.previewStop";
    private static final String OP_EVENTS = "owMotions.events";
    private static final String OP_EVENT_MESSAGES = "owMotions.eventMessages";

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwMotionHostProfile profile;
    private final ClassLoader hostLoader;

    NativeOwMotionBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwMotionHostProfile profile,
            final ClassLoader hostLoader) {
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.hostLoader = hostLoader;
    }

    /**
     * Creates a live runtime bridge for a reviewed Cubism version and host classloader.
     *
     * @param cubismVersion reviewed Cubism version string
     * @param hostLoader Cubism host classloader
     * @return optional bridge when both session and Motion profiles are reviewed
     */
    public static Optional<OwMotionService> createForHost(final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwMotionHostProfile> motionProfile = OwMotionHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || motionProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwMotionBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), motionProfile.get(), hostLoader));
    }

    /**
     * Creates a live delegating {@link OwMotionService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating Motion service
     */
    public static OwMotionService createLiveService() {
        return new OwMotionService() {
            private OwMotionService resolve() {
                return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                        .orElseGet(OwMotionService::unavailable);
            }

            @Override
            public List<MotionGroupSnapshot> listGroups() {
                return resolve().listGroups();
            }

            @Override
            public List<MotionSnapshot> listMotions() {
                return resolve().listMotions();
            }

            @Override
            public List<MotionSnapshot> listMotions(final String groupName) {
                return resolve().listMotions(groupName);
            }

            @Override
            public MotionSnapshot motion(final String motionId) {
                return resolve().motion(motionId);
            }

            @Override
            public MotionSnapshot importMotion(final String groupName, final Path sourceFile) {
                return resolve().importMotion(groupName, sourceFile);
            }

            @Override
            public MotionSnapshot importMotion(final String groupName, final UserFileHandle sourceFile) {
                return resolve().importMotion(groupName, sourceFile);
            }

            @Override
            public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
                return resolve().assignGroup(motionId, targetGroupName);
            }

            @Override
            public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
                return resolve().updateMotionSettings(request);
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final Path audioFile) {
                return resolve().bindAudio(motionId, audioFile);
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final UserFileHandle audioFile) {
                return resolve().bindAudio(motionId, audioFile);
            }

            @Override
            public MotionSnapshot clearAudio(final String motionId) {
                return resolve().clearAudio(motionId);
            }

            @Override
            public List<MotionSnapshot> deleteMotion(final String motionId) {
                return resolve().deleteMotion(motionId);
            }

            @Override
            public MotionPreviewState previewPlay(final String motionId) {
                return resolve().previewPlay(motionId);
            }

            @Override
            public MotionPreviewState previewStop() {
                return resolve().previewStop();
            }

            @Override
            public List<MotionEventSnapshot> listEvents(final String motionId) {
                return resolve().listEvents(motionId);
            }

            @Override
            public List<EventMessageSnapshot> recentEventMessages() {
                return resolve().recentEventMessages();
            }
        };
    }

    @Override
    public List<MotionGroupSnapshot> listGroups() {
        return OwViewerSessionKernel.onHostThread(OP_LIST_GROUPS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                return listV2Groups(session.project());
            }
            return listV1Groups(session.project());
        });
    }

    @Override
    public List<MotionSnapshot> listMotions() {
        return OwViewerSessionKernel.onHostThread(OP_LIST, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            return readAllMotionSnapshots(session.project());
        });
    }

    @Override
    public List<MotionSnapshot> listMotions(final String groupName) {
        final String target = groupName == null ? "" : groupName.trim();
        return OwViewerSessionKernel.onHostThread(OP_LIST, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            return readAllMotionSnapshots(session.project()).stream()
                    .filter(m -> target.equals(m.groupName()))
                    .toList();
        });
    }

    @Override
    public MotionSnapshot motion(final String motionId) {
        final String key = requireNonBlank(motionId, "motionId");
        return OwViewerSessionKernel.onHostThread(OP_GET, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                return snapshotOfV2Motion(appProject, entry);
            }
            final Object entry = findV1MotionEntry(session.project(), key);
            return snapshotOfV1Motion(entry);
        });
    }

    @Override
    public MotionSnapshot importMotion(final String groupName, final Path sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        final Path normalized = sourceFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException("Motion file does not exist: " + normalized);
        }
        final String targetGroup = groupName == null ? "" : groupName.trim();
        return OwViewerSessionKernel.onHostThread(OP_IMPORT, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final File file = normalized.toFile();
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                OwViewerSessionKernel.invokeRequiredStatus(
                        appProject,
                        profile.appProjectImportMotionMethod(),
                        new Class<?>[] {File.class},
                        new Object[] {file},
                        "Import motion " + file.getName());
                final Object entry = findV2MotionEntryByFile(appProject, file);
                if (!targetGroup.isEmpty()) {
                    final Object store = requireV2MotionStore(appProject);
                    OwViewerSessionKernel.invokeTwoArgByName(
                            store, profile.motionStoreAssignGroupMethod(), entry, targetGroup);
                }
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return snapshotOfV2Motion(appProject, entry);
            }
            final Class<?> v1MotionType = OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1MotionClass());
            final Object motionObj = OwViewerSessionKernel.newInstanceZeroArg(v1MotionType);
            OwViewerSessionKernel.invokeRequired(
                    motionObj, profile.v1MotionFilePathSetter(), new Class<?>[] {String.class}, new Object[] {
                        file.getPath()
                    });
            OwViewerSessionKernel.invokeRequired(
                    motionObj, profile.v1MotionGroupSetter(), new Class<?>[] {String.class}, new Object[] {targetGroup
                    });
            OwViewerSessionKernel.invokeSingleArgByName(motionObj, profile.v1MotionInitMethod(), session.project());
            OwViewerSessionKernel.invokeOptional(
                    motionObj, profile.v1MotionSetupMethod(), new Class<?>[0], new Object[0]);
            final Object rawMotions =
                    OwViewerSessionKernel.invokeZeroArgOrNull(session.project(), profile.v1ProjectMotionsGetter());
            if (rawMotions instanceof List<?> list) {
                OwViewerSessionKernel.invokeSingleArgByName(list, "add", motionObj);
            } else {
                OwViewerSessionKernel.invokeTwoArgByName(
                        session.project(), profile.v1ProjectAddMotionsMethod(), targetGroup, List.of(motionObj));
            }
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfV1Motion(motionObj);
        });
    }

    @Override
    public MotionSnapshot importMotion(final String groupName, final UserFileHandle sourceFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based importMotion must be invoked through CubismFacade.owMotions().");
    }

    @Override
    public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
        final String key = requireNonBlank(motionId, "motionId");
        final String group = targetGroupName == null ? "" : targetGroupName.trim();
        return OwViewerSessionKernel.onHostThread(OP_ASSIGN_GROUP, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                final Object store = requireV2MotionStore(appProject);
                OwViewerSessionKernel.invokeTwoArgByName(store, profile.motionStoreAssignGroupMethod(), entry, group);
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return snapshotOfV2Motion(appProject, entry);
            }
            final Object entry = findV1MotionEntry(session.project(), key);
            OwViewerSessionKernel.invokeRequired(
                    entry, profile.v1MotionGroupSetter(), new Class<?>[] {String.class}, new Object[] {group});
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfV1Motion(entry);
        });
    }

    @Override
    public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        final String key = requireNonBlank(request.motionId(), "motionId");
        return OwViewerSessionKernel.onHostThread(OP_UPDATE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                if (request.loop() != null) {
                    OwViewerSessionKernel.invokeRequired(
                            entry, profile.motionEntryLoopSetter(), new Class<?>[] {boolean.class}, new Object[] {
                                request.loop()
                            });
                }
                if (request.fadeInAvailableInLoop() != null) {
                    OwViewerSessionKernel.invokeRequired(
                            entry, profile.motionEntryFadeInLoopSetter(), new Class<?>[] {boolean.class}, new Object[] {
                                request.fadeInAvailableInLoop()
                            });
                }
                if (request.clearFadeInOverride()) {
                    OwViewerSessionKernel.invokeRequired(
                            entry, profile.motionEntryClearFadeInOverrideMethod(), new Class<?>[0], new Object[0]);
                } else if (request.fadeInOverrideMs() != null) {
                    OwViewerSessionKernel.invokeRequired(
                            entry,
                            profile.motionEntrySetFadeInOverrideMethod(),
                            new Class<?>[] {int.class},
                            new Object[] {request.fadeInOverrideMs()});
                }
                if (request.clearFadeOutOverride()) {
                    OwViewerSessionKernel.invokeRequired(
                            entry, profile.motionEntryClearFadeOutOverrideMethod(), new Class<?>[0], new Object[0]);
                } else if (request.fadeOutOverrideMs() != null) {
                    OwViewerSessionKernel.invokeRequired(
                            entry,
                            profile.motionEntrySetFadeOutOverrideMethod(),
                            new Class<?>[] {int.class},
                            new Object[] {request.fadeOutOverrideMs()});
                }
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return snapshotOfV2Motion(appProject, entry);
            }
            final Object entry = findV1MotionEntry(session.project(), key);
            if (request.loop() != null) {
                OwViewerSessionKernel.invokeRequired(
                        entry, profile.v1MotionLoopSetter(), new Class<?>[] {boolean.class}, new Object[] {
                            request.loop()
                        });
            }
            if (request.fadeInAvailableInLoop() != null) {
                OwViewerSessionKernel.invokeRequired(
                        entry, profile.v1MotionFadeInLoopSetter(), new Class<?>[] {boolean.class}, new Object[] {
                            request.fadeInAvailableInLoop()
                        });
            }
            if (request.clearFadeInOverride()) {
                OwViewerSessionKernel.invokeRequired(
                        entry,
                        profile.v1MotionFadeInRewriteSetter(),
                        new Class<?>[] {Integer.class, boolean.class},
                        new Object[] {null, Boolean.TRUE});
            } else if (request.fadeInOverrideMs() != null) {
                OwViewerSessionKernel.invokeRequired(
                        entry,
                        profile.v1MotionFadeInRewriteSetter(),
                        new Class<?>[] {Integer.class, boolean.class},
                        new Object[] {request.fadeInOverrideMs(), Boolean.TRUE});
            }
            if (request.clearFadeOutOverride()) {
                OwViewerSessionKernel.invokeRequired(
                        entry,
                        profile.v1MotionFadeOutRewriteSetter(),
                        new Class<?>[] {Integer.class, boolean.class},
                        new Object[] {null, Boolean.TRUE});
            } else if (request.fadeOutOverrideMs() != null) {
                OwViewerSessionKernel.invokeRequired(
                        entry,
                        profile.v1MotionFadeOutRewriteSetter(),
                        new Class<?>[] {Integer.class, boolean.class},
                        new Object[] {request.fadeOutOverrideMs(), Boolean.TRUE});
            }
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfV1Motion(entry);
        });
    }

    @Override
    public MotionSnapshot bindAudio(final String motionId, final Path audioFile) {
        final String key = requireNonBlank(motionId, "motionId");
        Objects.requireNonNull(audioFile, "audioFile");
        final Path normalized = audioFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException("Audio file does not exist: " + normalized);
        }
        return OwViewerSessionKernel.onHostThread(OP_BIND_AUDIO, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final File file = normalized.toFile();
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                final Object setting =
                        OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntrySettingGetter());
                if (setting != null) {
                    OwViewerSessionKernel.invokeRequired(
                            setting,
                            profile.motionSettingSoundPathSetter(),
                            new Class<?>[] {String.class},
                            new Object[] {file.getPath()});
                }
                OwViewerSessionKernel.invokeOptional(
                        entry, profile.motionEntryBindSoundMethod(), new Class<?>[] {String.class}, new Object[] {
                            file.getPath()
                        });
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return snapshotOfV2Motion(appProject, entry);
            }
            final Object entry = findV1MotionEntry(session.project(), key);
            OwViewerSessionKernel.invokeRequired(
                    entry, profile.v1MotionSetSoundFileMethod(), new Class<?>[] {File.class}, new Object[] {file});
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfV1Motion(entry);
        });
    }

    @Override
    public MotionSnapshot bindAudio(final String motionId, final UserFileHandle audioFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based bindAudio must be invoked through CubismFacade.owMotions().");
    }

    @Override
    public MotionSnapshot clearAudio(final String motionId) {
        final String key = requireNonBlank(motionId, "motionId");
        return OwViewerSessionKernel.onHostThread(OP_CLEAR_AUDIO, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                final Object setting =
                        OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntrySettingGetter());
                if (setting != null) {
                    OwViewerSessionKernel.invokeRequired(
                            setting,
                            profile.motionSettingSoundPathSetter(),
                            new Class<?>[] {String.class},
                            new Object[] {null});
                }
                OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
                OwViewerSessionKernel.notifyLifecycleWaiters();
                return snapshotOfV2Motion(appProject, entry);
            }
            final Object entry = findV1MotionEntry(session.project(), key);
            OwViewerSessionKernel.invokeRequired(
                    entry, profile.v1MotionRemoveSoundFileMethod(), new Class<?>[0], new Object[0]);
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return snapshotOfV1Motion(entry);
        });
    }

    @Override
    public List<MotionSnapshot> deleteMotion(final String motionId) {
        final String key = requireNonBlank(motionId, "motionId");
        return OwViewerSessionKernel.onHostThread(OP_DELETE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                OwViewerSessionKernel.invokeSingleArgByName(appProject, profile.appProjectDeleteMotionMethod(), entry);
            } else {
                final Object rawMotions =
                        OwViewerSessionKernel.invokeZeroArgOrNull(session.project(), profile.v1ProjectMotionsGetter());
                if (!(rawMotions instanceof List<?> list)) {
                    throw new IllegalStateException("OW v1 motions list is unavailable.");
                }
                final Object entry = findV1MotionEntry(session.project(), key);
                OwViewerSessionKernel.invokeSingleArgByName(list, "remove", entry);
            }
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return readAllMotionSnapshots(session.project());
        });
    }

    @Override
    public MotionPreviewState previewPlay(final String motionId) {
        final String key = requireNonBlank(motionId, "motionId");
        return OwViewerSessionKernel.onHostThread(OP_PREVIEW_PLAY, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final List<MotionEventSnapshot> motionEvents;
            final String resolvedId;
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                final MotionSnapshot snap = snapshotOfV2Motion(appProject, entry);
                resolvedId = snap.id();
                motionEvents = snap.events();
                final Object sdkWrapper =
                        OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntrySdkWrapperGetter());
                final Object hintBoard = resolveHintBoard(session);
                final Object setting =
                        OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntrySettingGetter());
                final Object soundFileObj = setting == null
                        ? null
                        : OwViewerSessionKernel.invokeZeroArgOrNull(setting, profile.motionSettingSoundFileGetter());
                final File soundFile = soundFileObj instanceof File f ? f : null;
                if (session.previewController() != null
                        && profile.previewControllerStartMotionMethod() != null
                        && sdkWrapper != null) {
                    invokeThreeArgStartMotion(
                            session.previewController(),
                            profile.previewControllerStartMotionMethod(),
                            sdkWrapper,
                            hintBoard,
                            soundFile);
                }
            } else {
                final Object entry = findV1MotionEntry(session.project(), key);
                final MotionSnapshot snap = snapshotOfV1Motion(entry);
                resolvedId = snap.id();
                motionEvents = snap.events();
                if (session.previewWidget() != null && profile.previewWidgetStartMotionMethod() != null) {
                    OwViewerSessionKernel.invokeSingleArgByName(
                            session.previewWidget(), profile.previewWidgetStartMotionMethod(), entry);
                }
            }
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return new MotionPreviewState(true, resolvedId, motionEvents, readEventMessages(session));
        });
    }

    @Override
    public MotionPreviewState previewStop() {
        return OwViewerSessionKernel.onHostThread(OP_PREVIEW_STOP, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                if (session.previewController() != null && profile.previewControllerMotionManagerGetter() != null) {
                    final Object manager = OwViewerSessionKernel.invokeZeroArgOrNull(
                            session.previewController(), profile.previewControllerMotionManagerGetter());
                    if (manager != null) {
                        OwViewerSessionKernel.invokeOptional(
                                manager, profile.motionManagerStopMethod(), new Class<?>[0], new Object[0]);
                        OwViewerSessionKernel.invokeOptional(
                                manager, profile.motionManagerStopSoundMethod(), new Class<?>[0], new Object[0]);
                    }
                }
            } else if (session.previewWidget() != null && profile.previewWidgetMotionManagerGetter() != null) {
                final Object manager = OwViewerSessionKernel.invokeZeroArgOrNull(
                        session.previewWidget(), profile.previewWidgetMotionManagerGetter());
                if (manager != null) {
                    OwViewerSessionKernel.invokeOptional(
                            manager, profile.v1MotionManagerStopMethod(), new Class<?>[0], new Object[0]);
                }
            }
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return new MotionPreviewState(false, "", List.of(), readEventMessages(session));
        });
    }

    @Override
    public List<MotionEventSnapshot> listEvents(final String motionId) {
        final String key = requireNonBlank(motionId, "motionId");
        return OwViewerSessionKernel.onHostThread(OP_EVENTS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                final Object entry = findV2MotionEntry(appProject, key);
                return readV2MotionEvents(entry);
            }
            findV1MotionEntry(session.project(), key);
            return List.of();
        });
    }

    @Override
    public List<EventMessageSnapshot> recentEventMessages() {
        return OwViewerSessionKernel.onHostThread(OP_EVENT_MESSAGES, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            return readEventMessages(session);
        });
    }

    private List<MotionGroupSnapshot> listV2Groups(final Object project) {
        final Object appProject = requireV2AppProject(project);
        final Object store = requireV2MotionStore(appProject);
        final Object rawGroups = OwViewerSessionKernel.invokeZeroArgOrNull(store, profile.motionStoreGroupsGetter());
        final List<MotionGroupSnapshot> out = new ArrayList<>();
        if (rawGroups instanceof Iterable<?> groups) {
            for (final Object group : groups) {
                if (group == null) {
                    continue;
                }
                final String name = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(group, profile.motionGroupNameGetter()));
                final Object rawMotions =
                        OwViewerSessionKernel.invokeZeroArgOrNull(group, profile.motionGroupMotionsGetter());
                final List<String> ids = new ArrayList<>();
                if (rawMotions instanceof Iterable<?> motions) {
                    for (final Object motion : motions) {
                        if (motion != null) {
                            ids.add(snapshotOfV2Motion(appProject, motion).id());
                        }
                    }
                }
                out.add(new MotionGroupSnapshot(name, ids));
            }
        }
        return List.copyOf(out);
    }

    private List<MotionGroupSnapshot> listV1Groups(final Object project) {
        final Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (final MotionSnapshot snap : readAllMotionSnapshots(project)) {
            grouped.computeIfAbsent(snap.groupName(), ignored -> new ArrayList<>())
                    .add(snap.id());
        }
        final List<MotionGroupSnapshot> out = new ArrayList<>(grouped.size());
        for (final Map.Entry<String, List<String>> entry : grouped.entrySet()) {
            out.add(new MotionGroupSnapshot(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(out);
    }

    private List<MotionSnapshot> readAllMotionSnapshots(final Object project) {
        final List<MotionSnapshot> out = new ArrayList<>();
        if (profile.isV2()) {
            final Object appProject = requireV2AppProject(project);
            final Object rawList =
                    OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectListMotionsMethod());
            if (rawList instanceof Iterable<?> iterable) {
                for (final Object entry : iterable) {
                    if (entry != null) {
                        out.add(snapshotOfV2Motion(appProject, entry));
                    }
                }
            }
        } else {
            final Object rawList = OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.v1ProjectMotionsGetter());
            if (rawList instanceof Iterable<?> iterable) {
                for (final Object entry : iterable) {
                    if (entry != null) {
                        out.add(snapshotOfV1Motion(entry));
                    }
                }
            }
        }
        return List.copyOf(out);
    }

    private Object findV2MotionEntry(final Object appProject, final String key) {
        final Object rawList =
                OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectListMotionsMethod());
        if (rawList instanceof Iterable<?> iterable) {
            for (final Object entry : iterable) {
                if (entry == null) {
                    continue;
                }
                final MotionSnapshot snap = snapshotOfV2Motion(appProject, entry);
                if (matchesMotion(snap, key)) {
                    return entry;
                }
            }
        }
        throw new IllegalArgumentException("Motion not found in active OW project: " + key);
    }

    private Object findV2MotionEntryByFile(final Object appProject, final File file) {
        final String targetPath = file.getAbsoluteFile().toPath().normalize().toString();
        final String targetName = file.getName();
        final Object rawList =
                OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectListMotionsMethod());
        Object fallbackByName = null;
        if (rawList instanceof Iterable<?> iterable) {
            for (final Object entry : iterable) {
                if (entry == null) {
                    continue;
                }
                final MotionSnapshot snap = snapshotOfV2Motion(appProject, entry);
                if (targetPath.equals(snap.filePath())) {
                    return entry;
                }
                if (targetName.equals(snap.name()) || snap.id().endsWith(targetName)) {
                    fallbackByName = entry;
                }
            }
        }
        if (fallbackByName != null) {
            return fallbackByName;
        }
        throw new IllegalStateException("Imported motion was not registered in OW project: " + file.getName());
    }

    private Object findV1MotionEntry(final Object project, final String key) {
        final Object rawList = OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.v1ProjectMotionsGetter());
        if (rawList instanceof Iterable<?> iterable) {
            for (final Object entry : iterable) {
                if (entry == null) {
                    continue;
                }
                final MotionSnapshot snap = snapshotOfV1Motion(entry);
                if (matchesMotion(snap, key)) {
                    return entry;
                }
            }
        }
        throw new IllegalArgumentException("Motion not found in active OW project: " + key);
    }

    private static boolean matchesMotion(final MotionSnapshot snap, final String key) {
        return key.equals(snap.id())
                || key.equals(snap.name())
                || key.equals(snap.filePath())
                || (!snap.filePath().isEmpty()
                        && Path.of(snap.filePath()).getFileName().toString().equals(key));
    }

    private MotionSnapshot snapshotOfV2Motion(final Object appProject, final Object entry) {
        final Object fileInfo = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryFileInfoGetter());
        final String relPath = fileInfo == null
                ? ""
                : OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(fileInfo, profile.motionFileInfoPathGetter()));
        final String name = fileInfo == null
                ? ""
                : OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(fileInfo, profile.motionFileInfoNameGetter()));
        final Object rawFile = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryFileGetter());
        final String filePath = rawFile instanceof File f ? f.getPath() : OwViewerSessionKernel.asString(rawFile);
        final String id = !relPath.isBlank() ? relPath : (!name.isBlank() ? name : filePath);
        final Object rawGroup = OwViewerSessionKernel.invokeSingleArgByName(
                appProject, profile.appProjectMotionGroupNameMethod(), entry);
        final String groupName = OwViewerSessionKernel.asString(rawGroup);
        final float duration = OwViewerSessionKernel.asFloat(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryDurationGetter()), 0.0f);
        final boolean loop = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryLoopGetter()));
        final boolean fadeInLoop = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryFadeInLoopGetter()));
        final Integer fadeInOrig = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryFadeInOriginalGetter()));
        final Integer fadeOutOrig = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryFadeOutOriginalGetter()));
        final Object setting = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntrySettingGetter());
        final Integer fadeInOverride = setting == null
                ? null
                : OwViewerSessionKernel.asInteger(OwViewerSessionKernel.invokeZeroArgOrNull(
                        setting, profile.motionSettingFadeInOverrideMsGetter()));
        final Integer fadeOutOverride = setting == null
                ? null
                : OwViewerSessionKernel.asInteger(OwViewerSessionKernel.invokeZeroArgOrNull(
                        setting, profile.motionSettingFadeOutOverrideMsGetter()));
        final String soundPath = setting == null
                ? ""
                : OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(setting, profile.motionSettingSoundPathGetter()));
        final List<MotionEventSnapshot> events = readV2MotionEvents(entry);
        return new MotionSnapshot(
                id,
                name.isBlank() ? id : name,
                groupName,
                filePath,
                duration,
                loop,
                fadeInLoop,
                fadeInOrig,
                fadeOutOrig,
                fadeInOverride,
                fadeOutOverride,
                soundPath,
                events);
    }

    private List<MotionEventSnapshot> readV2MotionEvents(final Object entry) {
        final Object rawEvents = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.motionEntryEventsGetter());
        final List<MotionEventSnapshot> out = new ArrayList<>();
        if (rawEvents instanceof Iterable<?> iterable) {
            for (final Object pair : iterable) {
                if (pair == null) {
                    continue;
                }
                final Integer timeMs =
                        OwViewerSessionKernel.asInteger(OwViewerSessionKernel.invokeZeroArgOrNull(pair, "getFirst"));
                final String value =
                        OwViewerSessionKernel.asString(OwViewerSessionKernel.invokeZeroArgOrNull(pair, "getSecond"));
                if (timeMs != null) {
                    out.add(new MotionEventSnapshot(timeMs, value));
                }
            }
        }
        return List.copyOf(out);
    }

    private MotionSnapshot snapshotOfV1Motion(final Object entry) {
        final String filePath = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFilePathGetter()));
        final String name = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionNameGetter()));
        final String id = !filePath.isBlank() ? filePath : name;
        final String groupName = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionGroupGetter()));
        final Integer durationMs = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionDurationMsGetter()));
        final float durationSeconds = durationMs == null ? 0.0f : durationMs / 1000.0f;
        final boolean loop = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionLoopGetter()));
        final boolean fadeInLoop = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFadeInLoopGetter()));
        final Integer fadeInOrig = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFadeInOrigGetter()));
        final Integer fadeOutOrig = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFadeOutOrigGetter()));
        final Integer fadeInRewrite = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFadeInRewriteGetter()));
        final Integer fadeOutRewrite = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionFadeOutRewriteGetter()));
        final String soundPath = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.v1MotionSoundPathGetter()));
        return new MotionSnapshot(
                id,
                name.isBlank() ? id : name,
                groupName,
                filePath,
                durationSeconds,
                loop,
                fadeInLoop,
                fadeInOrig,
                fadeOutOrig,
                fadeInRewrite,
                fadeOutRewrite,
                soundPath,
                List.of());
    }

    private Object resolveHintBoard(final NativeOwWindowController.LiveOwSession session) {
        if (session.previewWidget() == null || profile.previewWidgetHintBoardGetter() == null) {
            return null;
        }
        final Object direct = OwViewerSessionKernel.invokeZeroArgOrNull(
                session.previewWidget(), profile.previewWidgetHintBoardGetter());
        if (direct != null) {
            return direct;
        }
        return OwViewerSessionKernel.invokeOptional(
                session.previewWidget(),
                profile.previewWidgetHintBoardGetter(),
                new Class<?>[] {session.previewWidget().getClass()},
                new Object[] {session.previewWidget()});
    }

    private List<EventMessageSnapshot> readEventMessages(final NativeOwWindowController.LiveOwSession session) {
        final Object hintBoard = resolveHintBoard(session);
        if (hintBoard == null) {
            return List.of();
        }
        final Object entity = profile.hintBoardEntityGetter() == null
                ? hintBoard
                : OwViewerSessionKernel.invokeZeroArgOrNull(hintBoard, profile.hintBoardEntityGetter());
        if (entity == null) {
            return List.of();
        }
        final Object rawChildren = OwViewerSessionKernel.invokeZeroArgOrNull(entity, "getChildren");
        if (!(rawChildren instanceof Iterable<?> children)) {
            return List.of();
        }
        final List<EventMessageSnapshot> out = new ArrayList<>();
        for (final Object child : children) {
            if (child == null) {
                continue;
            }
            if (child.getClass().getName().equals(profile.eventMessageClass())
                    || OwViewerSessionKernel.invokeZeroArgOrNull(child, profile.eventMessageAddTimeGetter()) != null) {
                final Object rawTime =
                        OwViewerSessionKernel.invokeZeroArgOrNull(child, profile.eventMessageAddTimeGetter());
                final long addedTime = rawTime instanceof Number n ? n.longValue() : 0L;
                final Object rawText = OwViewerSessionKernel.invokeZeroArgOrNull(child, "getText");
                final String text = rawText == null ? child.toString() : rawText.toString();
                out.add(new EventMessageSnapshot(text, addedTime));
            }
        }
        return List.copyOf(out);
    }

    private static void invokeThreeArgStartMotion(
            final Object target, final String methodName, final Object arg0, final Object arg1, final Object arg2) {
        for (final OwViewerMemberCache.HostMember member :
                OwViewerMemberCache.declaredCandidates(target.getClass(), methodName, 3)) {
            try {
                member.invoke(target, arg0, arg1, arg2);
                return;
            } catch (InvocationTargetException ignored) {
                // Try next overload
            }
        }
    }

    private Object requireV2AppProject(final Object project) {
        final Object appProject = OwViewerSessionKernel.resolveAppProject(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            throw new IllegalStateException("OWViewer v2 application project is unavailable.");
        }
        return appProject;
    }

    private Object requireV2MotionStore(final Object appProject) {
        final Object store =
                OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectMotionStoreGetter());
        if (store == null) {
            throw new IllegalStateException("OWViewer v2 motion store is unavailable.");
        }
        return store;
    }

    private static String requireNonBlank(final String value, final String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value.trim();
    }
}
