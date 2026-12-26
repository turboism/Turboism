package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Runtime bridge for {@link OwHitAreaService} backed by {@link OwViewerSessionKernel} and
 * {@link OwHitAreaHostProfile}.
 */
public final class NativeOwHitAreaBridge implements OwHitAreaService {

    private static final String SERVICE_NAME = "owHitAreas";
    private static final String OP_LIST = "owHitAreas.list";
    private static final String OP_GET = "owHitAreas.get";
    private static final String OP_DRAWABLES = "owHitAreas.drawables";
    private static final String OP_CREATE = "owHitAreas.create";
    private static final String OP_RENAME = "owHitAreas.rename";
    private static final String OP_BIND = "owHitAreas.bind";
    private static final String OP_DELETE = "owHitAreas.delete";

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwHitAreaHostProfile profile;
    private final ClassLoader hostLoader;

    NativeOwHitAreaBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwHitAreaHostProfile profile,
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
     * @return optional bridge when both session and HitArea profiles are reviewed
     */
    public static Optional<OwHitAreaService> createForHost(final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwHitAreaHostProfile> hitAreaProfile = OwHitAreaHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || hitAreaProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwHitAreaBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), hitAreaProfile.get(), hostLoader));
    }

    /**
     * Creates a live delegating {@link OwHitAreaService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating HitArea service
     */
    public static OwHitAreaService createLiveService() {
        return new OwHitAreaService() {
            private OwHitAreaService resolve() {
                return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                        .orElseGet(OwHitAreaService::unavailable);
            }

            @Override
            public List<HitAreaSnapshot> listHitAreas() {
                return resolve().listHitAreas();
            }

            @Override
            public HitAreaSnapshot hitArea(final String idOrName) {
                return resolve().hitArea(idOrName);
            }

            @Override
            public List<String> listAvailableDrawables() {
                return resolve().listAvailableDrawables();
            }

            @Override
            public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
                return resolve().createHitArea(drawableId, name);
            }

            @Override
            public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
                return resolve().renameHitArea(idOrName, newName);
            }

            @Override
            public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
                return resolve().bindHitAreaDrawable(idOrName, newDrawableId);
            }

            @Override
            public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
                return resolve().deleteHitArea(idOrName);
            }
        };
    }

    @Override
    public List<HitAreaSnapshot> listHitAreas() {
        return OwViewerSessionKernel.onHostThread(OP_LIST, this::listHitAreasOnHost);
    }

    @Override
    public HitAreaSnapshot hitArea(final String idOrName) {
        final String key = requireNonBlank(idOrName, "idOrName");
        return OwViewerSessionKernel.onHostThread(OP_GET, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final Object found = findHitAreaEntry(readHitAreasList(model), key);
            return snapshotOf(found);
        });
    }

    @Override
    public List<String> listAvailableDrawables() {
        return OwViewerSessionKernel.onHostThread(OP_DRAWABLES, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final Object coreModel = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelSdkModelGetter());
            if (coreModel == null) {
                return List.of();
            }
            final Object rawViews =
                    OwViewerSessionKernel.invokeZeroArgOrNull(coreModel, profile.coreModelDrawableViewsGetter());
            final List<String> ids = new ArrayList<>();
            if (rawViews instanceof Object[] array) {
                for (final Object view : array) {
                    final String id = readDrawableId(view);
                    if (!id.isBlank()) {
                        ids.add(id);
                    }
                }
            } else if (rawViews instanceof Iterable<?> iterable) {
                for (final Object view : iterable) {
                    final String id = readDrawableId(view);
                    if (!id.isBlank()) {
                        ids.add(id);
                    }
                }
            }
            return List.copyOf(ids);
        });
    }

    @Override
    public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
        final String targetDrawableId = requireNonBlank(drawableId, "drawableId");
        final String resolvedName = (name == null || name.isBlank()) ? targetDrawableId : name.trim();
        return OwViewerSessionKernel.onHostThread(OP_CREATE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final List<?> hitAreas = readRequiredHitAreasList(model);
            final Object drawableView = requireDrawableView(model, targetDrawableId);
            final Object created = instantiateHitArea(model, drawableView, resolvedName);
            OwViewerSessionKernel.invokeSingleArgByName(hitAreas, "add", created);
            refreshAfterMutation(session.project(), model);
            return snapshotOf(created);
        });
    }

    @Override
    public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
        final String key = requireNonBlank(idOrName, "idOrName");
        final String resolvedName = requireNonBlank(newName, "newName");
        return OwViewerSessionKernel.onHostThread(OP_RENAME, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final Object entry = findHitAreaEntry(readHitAreasList(model), key);
            OwViewerSessionKernel.invokeRequired(
                    entry, profile.hitAreaNameSetter(), new Class<?>[] {String.class}, new Object[] {resolvedName});
            refreshAfterMutation(session.project(), model);
            return snapshotOf(entry);
        });
    }

    @Override
    public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
        final String key = requireNonBlank(idOrName, "idOrName");
        final String targetDrawableId = requireNonBlank(newDrawableId, "newDrawableId");
        return OwViewerSessionKernel.onHostThread(OP_BIND, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final List<?> hitAreas = readRequiredHitAreasList(model);
            final int index = findHitAreaIndex(hitAreas, key);
            final String preservedName = OwViewerSessionKernel.asString(
                    OwViewerSessionKernel.invokeZeroArgOrNull(hitAreas.get(index), profile.hitAreaNameGetter()));
            final Object drawableView = requireDrawableView(model, targetDrawableId);
            final Object replacement =
                    instantiateHitArea(model, drawableView, preservedName.isBlank() ? targetDrawableId : preservedName);
            OwViewerSessionKernel.invokeRequired(
                    hitAreas, "set", new Class<?>[] {int.class, Object.class}, new Object[] {index, replacement});
            refreshAfterMutation(session.project(), model);
            return snapshotOf(replacement);
        });
    }

    @Override
    public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
        final String key = requireNonBlank(idOrName, "idOrName");
        return OwViewerSessionKernel.onHostThread(OP_DELETE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            final Object model = OwViewerSessionKernel.requireLoadedModel(
                    session.project(), profile.projectModelGetter(), SERVICE_NAME);
            final List<?> hitAreas = readRequiredHitAreasList(model);
            final int index = findHitAreaIndex(hitAreas, key);
            OwViewerSessionKernel.invokeRequired(hitAreas, "remove", new Class<?>[] {int.class}, new Object[] {index});
            refreshAfterMutation(session.project(), model);
            return snapshotList(hitAreas);
        });
    }

    private List<HitAreaSnapshot> listHitAreasOnHost() {
        final NativeOwWindowController.LiveOwSession session =
                OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
        final Object model =
                OwViewerSessionKernel.requireLoadedModel(session.project(), profile.projectModelGetter(), SERVICE_NAME);
        return snapshotList(readHitAreasList(model));
    }

    private List<?> readHitAreasList(final Object model) {
        final Object raw = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelHitAreasGetter());
        if (raw instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    private List<?> readRequiredHitAreasList(final Object model) {
        final Object raw = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelHitAreasGetter());
        if (raw instanceof List<?> list) {
            return list;
        }
        throw new IllegalStateException("OW model HitAreas list is unavailable.");
    }

    private Object requireDrawableView(final Object model, final String drawableId) {
        final Object coreModel = OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelSdkModelGetter());
        if (coreModel == null) {
            throw new IllegalStateException("OW CubismModel is unavailable for Drawable lookup.");
        }
        final Object found = OwViewerSessionKernel.invokeOptional(
                coreModel, profile.coreModelFindDrawableMethod(), new Class<?>[] {String.class}, new Object[] {
                    drawableId
                });
        if (found != null) {
            return found;
        }
        final Object rawViews =
                OwViewerSessionKernel.invokeZeroArgOrNull(coreModel, profile.coreModelDrawableViewsGetter());
        if (rawViews instanceof Object[] array) {
            for (final Object view : array) {
                if (drawableId.equals(readDrawableId(view))) {
                    return view;
                }
            }
        } else if (rawViews instanceof Iterable<?> iterable) {
            for (final Object view : iterable) {
                if (drawableId.equals(readDrawableId(view))) {
                    return view;
                }
            }
        }
        throw new IllegalArgumentException("Drawable ID not found on active OW model: " + drawableId);
    }

    private Object instantiateHitArea(final Object model, final Object drawableView, final String name) {
        final Class<?> hitAreaType = OwViewerSessionKernel.loadHostClass(hostLoader, profile.hitAreaSdkClass());
        final Object entry = OwViewerSessionKernel.newInstanceSingleArg(hitAreaType, drawableView);
        OwViewerSessionKernel.invokeRequired(
                entry, profile.hitAreaNameSetter(), new Class<?>[] {String.class}, new Object[] {name});
        OwViewerSessionKernel.invokeOptional(
                entry, profile.hitAreaInitMethod(), new Class<?>[] {model.getClass()}, new Object[] {model});
        return entry;
    }

    private void refreshAfterMutation(final Object project, final Object model) {
        OwViewerSessionKernel.markProjectDirty(project, profile.projectDirtySetter());
        OwViewerSessionKernel.invokeZeroArgOrNull(model, profile.modelUpdateMethod());
        OwViewerSessionKernel.notifyLifecycleWaiters();
    }

    private Object findHitAreaEntry(final List<?> list, final String idOrName) {
        final int index = findHitAreaIndex(list, idOrName);
        return list.get(index);
    }

    private int findHitAreaIndex(final List<?> list, final String idOrName) {
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (item == null) {
                continue;
            }
            final HitAreaSnapshot snap = snapshotOf(item);
            if (idOrName.equals(snap.id()) || idOrName.equals(snap.name()) || idOrName.equals(snap.drawableId())) {
                return i;
            }
        }
        throw new IllegalArgumentException("HitArea not found in active OW model: " + idOrName);
    }

    private List<HitAreaSnapshot> snapshotList(final List<?> list) {
        final List<HitAreaSnapshot> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item != null) {
                out.add(snapshotOf(item));
            }
        }
        return List.copyOf(out);
    }

    private HitAreaSnapshot snapshotOf(final Object hitArea) {
        final String id = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(hitArea, profile.hitAreaIdGetter()));
        final String name = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(hitArea, profile.hitAreaNameGetter()));
        final Object drawable = OwViewerSessionKernel.invokeZeroArgOrNull(hitArea, profile.hitAreaDrawableGetter());
        final String drawableId = drawable == null ? id : readDrawableId(drawable);
        return new HitAreaSnapshot(id, name, drawableId.isBlank() ? id : drawableId);
    }

    private String readDrawableId(final Object drawableView) {
        if (drawableView == null) {
            return "";
        }
        return OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(drawableView, profile.drawableViewIdGetter()));
    }

    private static String requireNonBlank(final String value, final String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value.trim();
    }
}
