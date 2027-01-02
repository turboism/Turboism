package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Dual-generation runtime bridge for {@link OwUserDataService} backed by
 * {@link OwViewerSessionKernel} and {@link OwUserDataHostProfile}.
 */
public final class NativeOwUserDataBridge implements OwUserDataService {

    private static final String SERVICE_NAME = "owUserData";
    private static final String OP_LIST = "owUserData.list";
    private static final String OP_IMPORT = "owUserData.import";
    private static final String OP_UNLOAD = "owUserData.unload";

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwUserDataHostProfile profile;
    private final ClassLoader hostLoader;

    NativeOwUserDataBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwUserDataHostProfile profile,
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
     * @return optional bridge when both session and UserData profiles are reviewed
     */
    public static Optional<OwUserDataService> createForHost(final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwUserDataHostProfile> userDataProfile = OwUserDataHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || userDataProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwUserDataBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), userDataProfile.get(), hostLoader));
    }

    /**
     * Creates a live delegating {@link OwUserDataService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating UserData service
     */
    public static OwUserDataService createLiveService() {
        return new OwUserDataService() {
            private OwUserDataService resolve() {
                return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                        .orElseGet(OwUserDataService::unavailable);
            }

            @Override
            public UserDataSnapshot listUserData() {
                return resolve().listUserData();
            }

            @Override
            public UserDataSnapshot importUserData(final Path sourceFile) {
                return resolve().importUserData(sourceFile);
            }

            @Override
            public UserDataSnapshot importUserData(final UserFileHandle sourceFile) {
                return resolve().importUserData(sourceFile);
            }

            @Override
            public UserDataSnapshot unloadUserData() {
                return resolve().unloadUserData();
            }
        };
    }

    @Override
    public UserDataSnapshot listUserData() {
        return OwViewerSessionKernel.onHostThread(OP_LIST, this::readUserDataOnHost);
    }

    @Override
    public UserDataSnapshot importUserData(final Path sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        final Path normalized = sourceFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException("UserData file does not exist: " + normalized);
        }
        return OwViewerSessionKernel.onHostThread(OP_IMPORT, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final File file = normalized.toFile();
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                OwViewerSessionKernel.invokeRequiredStatus(
                        appProject,
                        profile.appProjectImportUserDataMethod(),
                        new Class<?>[] {File.class},
                        new Object[] {file},
                        "Import UserData " + normalized);
            } else {
                importV1UserData(session.project(), file);
            }
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return readUserDataFromProject(session.project());
        });
    }

    @Override
    public UserDataSnapshot importUserData(final UserFileHandle sourceFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based importUserData must be invoked through CubismFacade.owUserData().");
    }

    @Override
    public UserDataSnapshot unloadUserData() {
        return OwViewerSessionKernel.onHostThread(OP_UNLOAD, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            if (profile.isV2()) {
                final Object appProject = requireV2AppProject(session.project());
                OwViewerSessionKernel.invokeRequired(
                        appProject, profile.appProjectUnloadUserDataMethod(), new Class<?>[0], new Object[0]);
            } else {
                final Object existing =
                        OwViewerSessionKernel.invokeZeroArgOrNull(session.project(), profile.v1ProjectUserDataGetter());
                if (existing != null) {
                    OwViewerSessionKernel.invokeOptional(
                            existing, profile.v1UserDataDeleteMethod(), new Class<?>[0], new Object[0]);
                }
                OwViewerSessionKernel.invokeSingleArgByName(session.project(), profile.v1ProjectUserDataSetter(), null);
            }
            OwViewerSessionKernel.markProjectDirty(session.project(), profile.projectDirtySetter());
            OwViewerSessionKernel.notifyLifecycleWaiters();
            return readUserDataFromProject(session.project());
        });
    }

    private UserDataSnapshot readUserDataOnHost() {
        final NativeOwWindowController.LiveOwSession session =
                OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
        return readUserDataFromProject(session.project());
    }

    private UserDataSnapshot readUserDataFromProject(final Object project) {
        if (profile.isV2()) {
            return readV2UserData(project);
        }
        return readV1UserData(project);
    }

    private UserDataSnapshot readV2UserData(final Object project) {
        final Object appProject = requireV2AppProject(project);
        final Object holder =
                OwViewerSessionKernel.invokeZeroArgOrNull(appProject, profile.appProjectUserDataHolderGetter());
        if (holder == null) {
            return new UserDataSnapshot(false, "", List.of());
        }
        final Object entry = OwViewerSessionKernel.invokeZeroArgOrNull(holder, profile.userDataHolderEntryGetter());
        if (entry == null) {
            return new UserDataSnapshot(false, "", List.of());
        }
        final Object rawFile = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.userDataEntryFileGetter());
        final String filePath = rawFile instanceof File f ? f.getPath() : OwViewerSessionKernel.asString(rawFile);
        final Object rawList = OwViewerSessionKernel.invokeZeroArgOrNull(entry, profile.userDataEntryListGetter());
        final List<UserDataEntrySnapshot> items = new ArrayList<>();
        if (rawList instanceof Iterable<?> iterable) {
            for (final Object item : iterable) {
                if (item == null) {
                    continue;
                }
                final String targetType = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(item, profile.userDataItemTargetTypeGetter()));
                final String targetId = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(item, profile.userDataItemTargetIdGetter()));
                final String value = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.invokeZeroArgOrNull(item, profile.userDataItemValueGetter()));
                items.add(new UserDataEntrySnapshot(targetType, targetId, value));
            }
        }
        return new UserDataSnapshot(true, filePath, items);
    }

    private UserDataSnapshot readV1UserData(final Object project) {
        final Object userData = OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.v1ProjectUserDataGetter());
        if (userData == null) {
            return new UserDataSnapshot(false, "", List.of());
        }
        final Object jsonWrapper = OwViewerSessionKernel.invokeZeroArgOrNull(userData, profile.v1UserDataJsonGetter());
        if (jsonWrapper == null) {
            return new UserDataSnapshot(true, "", List.of());
        }
        final Object rawFile =
                OwViewerSessionKernel.invokeZeroArgOrNull(jsonWrapper, profile.v1UserDataJsonFileGetter());
        final String filePath = rawFile instanceof File f ? f.getPath() : OwViewerSessionKernel.asString(rawFile);
        final Object parsed =
                OwViewerSessionKernel.invokeZeroArgOrNull(jsonWrapper, profile.v1UserDataJsonParsedGetter());
        final List<UserDataEntrySnapshot> items = new ArrayList<>();
        final Object rawNodes = parsed == null
                ? null
                : OwViewerSessionKernel.readFieldOrNull(parsed, profile.v1UserDataParsedListField());
        if (rawNodes instanceof Iterable<?> iterable) {
            for (final Object node : iterable) {
                if (node == null) {
                    continue;
                }
                final String targetType = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.readFieldOrNull(node, profile.v1UserDataItemTargetField()));
                final String targetId = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.readFieldOrNull(node, profile.v1UserDataItemIdField()));
                final String value = OwViewerSessionKernel.asString(
                        OwViewerSessionKernel.readFieldOrNull(node, profile.v1UserDataItemValueField()));
                items.add(new UserDataEntrySnapshot(targetType, targetId, value));
            }
        }
        return new UserDataSnapshot(true, filePath, items);
    }

    private void importV1UserData(final Object project, final File file) {
        final Class<?> userDataJsonType =
                OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1UserDataJsonClass());
        final Object companion =
                OwViewerSessionKernel.readFieldOrNull(userDataJsonType, profile.v1UserDataJsonCompanionField());
        final Object jsonWrapper;
        if (companion != null) {
            jsonWrapper =
                    OwViewerSessionKernel.invokeSingleArgByName(companion, profile.v1UserDataJsonLoadMethod(), file);
        } else {
            jsonWrapper = OwViewerSessionKernel.newInstanceSingleArg(userDataJsonType, file);
        }
        final Class<?> userDataType = OwViewerSessionKernel.loadHostClass(hostLoader, profile.v1UserDataClass());
        final Object userData = OwViewerSessionKernel.newInstanceSingleArg(userDataType, jsonWrapper);
        OwViewerSessionKernel.invokeSingleArgByName(userData, profile.v1UserDataInitMethod(), project);
        OwViewerSessionKernel.invokeSingleArgByName(project, profile.v1ProjectUserDataSetter(), userData);
    }

    private Object requireV2AppProject(final Object project) {
        final Object appProject = OwViewerSessionKernel.resolveAppProject(project, profile.projectAppProjectGetter());
        if (appProject == null) {
            throw new IllegalStateException("OWViewer v2 application project is unavailable.");
        }
        return appProject;
    }
}
