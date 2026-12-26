package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.OwViewerSessionKernel;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Host bridge for {@link AnimationParameterBookmarkService} backed by
 * {@link AnimationParameterBookmarkHostProfile}.
 *
 * <p>The bridge reads the scene's carrier track order and each carrier track's
 * {@code ParameterBookmarkLabelSet}, and writes through the native Animator edit envelope:
 * {@code ACEditMode.beginEdit} → one {@code SimpleUndo} snapshot per undoable target →
 * {@code GroupUndo.addEdit} → mutation → {@code CECompletePack.updateProject()} /
 * {@code repaintCanvas(true)} → {@code ACEditMode.endEdit}. A failed postcondition rolls the group
 * undo back before the edit mode closes, so a rejected write never leaves a half-applied label
 * list behind.</p>
 *
 * <p>Every host class and member name comes from the reviewed
 * {@code animation-parameter-bookmark} table, including the label handler class the holder's
 * {@code getLabelHandler()} returns — {@code adapters.k} up to {@code 5.1.03} and
 * {@code adapters.l} from {@code 5.2.00}. Nothing here restates an obfuscated host literal.</p>
 *
 * <p>Only {@code LIVE2D_MODEL} and {@code MOC3} tracks carry parameter bookmarks. Any other track
 * kind fails closed with {@link IllegalArgumentException} before the edit mode opens.</p>
 */
public final class NativeAnimationParameterBookmarkService implements AnimationParameterBookmarkService {

    private static final String READ_OPERATION = "Animator parameter bookmark read";
    private static final String WRITE_OPERATION = "Animator parameter bookmark write";
    private static final String UNDO_LABEL_PREFIX = "Turboism: ";

    private static final String APP_CONTROLLER_CLASS = "com/live2d/cubism/CEAppCtrl";
    private static final String SCENE_DOCUMENT_CLASS = "com/live2d/cubism/doc/animation/CSceneDocument";
    private static final String ANIMATION_CONTENT_CLASS = "com/live2d/cubism/doc/animation/CAnimationFileContent";
    private static final String MODEL_TRACK_CLASS =
            "com/live2d/cubism/doc/animation/movie/track/CMvTrack_Live2DModel_Source";
    private static final String MOC3_TRACK_CLASS = "com/live2d/cubism/doc/animation/movie/track/CMvTrack_Moc3_Source";
    private static final String HOLDER_CLASS =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/adapters/IParameterBookmarkHolder";
    private static final String LABEL_SET_CLASS =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/ParameterBookmarkLabelSet";
    private static final String CARRIER_TRACK_SET_CLASS =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/ParameterBookmarkLabelCarrierTrackSet";
    private static final String LABEL_CLASS =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/adapters/CustomListKeyObject";
    private static final String SIMPLE_UNDO_CLASS = "com/live2d/undo/SimpleUndo";
    private static final String PARAMETER_ID_CLASS = "com/live2d/cubism/doc/model/id/CParameterId";
    private static final String PARAMETER_ID_LIST_CLASS = "com/live2d/type/CArrayList";
    private static final String VECTOR_CLASS = "com/live2d/graphics3d/type/GVector2";
    private static final String POINT_CLASS = "com/live2d/type/CPoint";

    private final AnimationParameterBookmarkHostProfile profile;
    private final HostReflection host;
    private final Class<?> appControllerClass;
    private final Class<?> sceneDocumentClass;
    private final Class<?> animationContentClass;
    private final Class<?> modelTrackClass;
    private final Class<?> moc3TrackClass;
    private final Class<?> holderClass;
    private final Class<?> labelSetClass;
    private final Class<?> carrierTrackSetClass;
    private final Class<?> labelClass;
    private final Class<?> simpleUndoClass;
    private final Class<?> parameterIdClass;
    private final Class<?> parameterIdListClass;
    private final Class<?> vectorClass;
    private final Class<?> pointClass;

    NativeAnimationParameterBookmarkService(
            final AnimationParameterBookmarkHostProfile profile, final ClassLoader hostClassLoader) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.host = new HostReflection(Objects.requireNonNull(hostClassLoader, "hostClassLoader"));
        this.appControllerClass = host.load(APP_CONTROLLER_CLASS);
        this.sceneDocumentClass = host.load(SCENE_DOCUMENT_CLASS);
        this.animationContentClass = host.load(ANIMATION_CONTENT_CLASS);
        this.modelTrackClass = host.load(MODEL_TRACK_CLASS);
        this.moc3TrackClass = host.load(MOC3_TRACK_CLASS);
        this.holderClass = host.load(HOLDER_CLASS);
        this.labelSetClass = host.load(LABEL_SET_CLASS);
        this.carrierTrackSetClass = host.load(CARRIER_TRACK_SET_CLASS);
        this.labelClass = host.load(LABEL_CLASS);
        this.simpleUndoClass = host.load(SIMPLE_UNDO_CLASS);
        this.parameterIdClass = host.load(PARAMETER_ID_CLASS);
        this.parameterIdListClass = host.load(PARAMETER_ID_LIST_CLASS);
        this.vectorClass = host.load(VECTOR_CLASS);
        this.pointClass = host.load(POINT_CLASS);
    }

    /**
     * Creates the bridge for one reviewed Cubism Editor version and host class loader.
     *
     * @param cubismVersion exact reviewed Cubism Editor version string
     * @param hostClassLoader Cubism host class loader
     * @return the bridge, or empty when the version declares no reviewed bookmark profile
     */
    public static Optional<AnimationParameterBookmarkService> createForHost(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        if (hostClassLoader == null) {
            return Optional.empty();
        }
        return AnimationParameterBookmarkHostProfile.forVersion(cubismVersion)
                .map(profile -> new NativeAnimationParameterBookmarkService(profile, hostClassLoader));
    }

    /**
     * Creates a live service that re-resolves the admitted host generation on every call.
     *
     * @return live delegating Animator parameter bookmark service
     */
    public static AnimationParameterBookmarkService createLiveService() {
        return new AnimationParameterBookmarkService() {
            private AnimationParameterBookmarkService resolve() {
                return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                        .orElseGet(AnimationParameterBookmarkService::unavailable);
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                return resolve().scene();
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                return resolve().scene(sceneName);
            }

            @Override
            public List<ParameterBookmarkSceneSnapshot> scenes() {
                return resolve().scenes();
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                return resolve().createLabel(request);
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                return resolve().renameLabel(sceneName, trackGuid, labelIndex, title);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final List<ParameterId> paramIds) {
                return resolve().updateLabelParameters(sceneName, trackGuid, labelIndex, paramIds);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                return resolve().updateLabelPosition(sceneName, trackGuid, labelIndex, position);
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                return resolve().deleteLabel(sceneName, trackGuid, labelIndex);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                return resolve().moveLabel(sceneName, trackGuid, fromIndex, toIndex);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                return resolve().moveCarrierTrack(sceneName, trackGuid, toIndex);
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                return resolve().copyLabels(request);
            }
        };
    }

    // ------------------------------------------------------------------
    // read projections
    // ------------------------------------------------------------------

    @Override
    public ParameterBookmarkSceneSnapshot scene() {
        return EditorHostThread.dispatch(READ_OPERATION, () -> project(requireSceneDocument("")));
    }

    @Override
    public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
        return EditorHostThread.dispatch(READ_OPERATION, () -> project(requireSceneDocument(sceneName)));
    }

    @Override
    public List<ParameterBookmarkSceneSnapshot> scenes() {
        return EditorHostThread.dispatch(READ_OPERATION, () -> {
            final List<ParameterBookmarkSceneSnapshot> snapshots = new ArrayList<>();
            for (final Object sceneDocument : allSceneDocuments()) {
                snapshots.add(project(sceneDocument));
            }
            return List.copyOf(snapshots);
        });
    }

    private ParameterBookmarkSceneSnapshot project(final Object sceneDocument) {
        final Object sceneSource = requireSceneSource(sceneDocument);
        final String sceneName = text(call(sceneSource, AnimationParameterBookmarkMember.SCENE_NAME_GETTER));
        final String sceneGuid = guidText(call(sceneSource, AnimationParameterBookmarkMember.SCENE_GUID_GETTER));
        final Object carrierTrackSet =
                call(sceneSource, AnimationParameterBookmarkMember.SCENE_CARRIER_TRACK_SET_GETTER);
        final List<String> carrierTrackGuids = new ArrayList<>();
        final List<ParameterBookmarkTrackSnapshot> tracks = new ArrayList<>();
        if (carrierTrackSet != null) {
            for (final Object rawGuid :
                    list(call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_SORTED_TRACKS_GETTER))) {
                if (rawGuid == null) {
                    continue;
                }
                carrierTrackGuids.add(guidText(rawGuid));
                final Object trackSource =
                        call(sceneSource, AnimationParameterBookmarkMember.SCENE_TRACK_SOURCE_METHOD, rawGuid);
                final String trackName = trackSource == null
                        ? ""
                        : text(call(trackSource, AnimationParameterBookmarkMember.TRACK_NAME_GETTER));
                final List<ParameterBookmarkSnapshot> labels = new ArrayList<>();
                final List<Object> registered = labelObjects(carrierTrackSet, trackSource, rawGuid);
                for (int index = 0; index < registered.size(); index++) {
                    labels.add(labelSnapshot(index, registered.get(index)));
                }
                tracks.add(new ParameterBookmarkTrackSnapshot(guidText(rawGuid), trackName, labels));
            }
        }
        return new ParameterBookmarkSceneSnapshot(sceneName, sceneGuid, carrierTrackGuids, tracks);
    }

    private List<Object> labelObjects(final Object carrierTrackSet, final Object trackSource, final Object trackGuid) {
        final List<Object> registered =
                list(call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_TRACK_LABELS_METHOD, trackGuid));
        if (!registered.isEmpty() || trackSource == null || !holderClass.isInstance(trackSource)) {
            return registered;
        }
        final Object labelSet = call(trackSource, AnimationParameterBookmarkMember.HOLDER_LABEL_SET_GETTER);
        return labelSet == null
                ? List.of()
                : list(call(labelSet, AnimationParameterBookmarkMember.LABEL_SET_LABELS_GETTER));
    }

    private ParameterBookmarkSnapshot labelSnapshot(final int index, final Object label) {
        final Object windowPosition = call(label, AnimationParameterBookmarkMember.LABEL_WINDOW_POSITION_GETTER);
        final ParameterBookmarkPosition position = new ParameterBookmarkPosition(
                vector(call(label, AnimationParameterBookmarkMember.LABEL_TRACK_POSITION_GETTER)),
                vector(call(label, AnimationParameterBookmarkMember.LABEL_CANVAS_POSITION_GETTER)),
                vector(call(label, AnimationParameterBookmarkMember.LABEL_VIEW_POSITION_GETTER)),
                windowPosition == null
                        ? 0
                        : intValue(call(windowPosition, AnimationParameterBookmarkMember.POINT_X_GETTER)),
                windowPosition == null
                        ? 0
                        : intValue(call(windowPosition, AnimationParameterBookmarkMember.POINT_Y_GETTER)));
        final List<ParameterId> paramIds = new ArrayList<>();
        for (final Object parameterId : list(call(label, AnimationParameterBookmarkMember.LABEL_PARAM_IDS_GETTER))) {
            if (parameterId != null) {
                paramIds.add(new ParameterId(idText(parameterId)));
            }
        }
        return new ParameterBookmarkSnapshot(
                index, text(call(label, AnimationParameterBookmarkMember.LABEL_TITLE_GETTER)), paramIds, position);
    }

    // ------------------------------------------------------------------
    // bookmark writes
    // ------------------------------------------------------------------

    @Override
    public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(request.sceneName());
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object trackGuid = requireTrackGuid(sceneSource, request.trackGuid());
            final Object trackSource = requireCarrierTrack(sceneSource, trackGuid, request.trackGuid());
            requireLabelHandler(trackSource);
            final Object[] created = new Object[1];
            write(
                    sceneDocument,
                    undoableTargets(sceneSource, trackSource),
                    UNDO_LABEL_PREFIX + "Add Parameter Bookmark",
                    () -> {
                        final Object carrierTrackSet = ensureCarrierTrackSet(sceneSource);
                        ensureCarrierTrack(carrierTrackSet, trackGuid);
                        final Object labelSet = ensureLabelSet(trackSource);
                        final Object bookmark = host.construct(labelClass);
                        call(bookmark, AnimationParameterBookmarkMember.LABEL_TITLE_SETTER, request.title());
                        call(
                                bookmark,
                                AnimationParameterBookmarkMember.LABEL_PARAM_IDS_SETTER,
                                parameterIdList(trackSource, request.paramIds(), request.trackGuid()));
                        call(bookmark, AnimationParameterBookmarkMember.LABEL_OWNER_TRACK_SETTER, trackGuid);
                        applyPosition(bookmark, request.position());
                        list(call(labelSet, AnimationParameterBookmarkMember.LABEL_SET_LABELS_GETTER))
                                .add(bookmark);
                        call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_ADD_LABEL_METHOD, bookmark);
                        created[0] = bookmark;
                    },
                    () -> created[0] != null);
            return createdLabel(sceneDocument, request.trackGuid(), created[0]);
        });
    }

    @Override
    public ParameterBookmarkSceneSnapshot renameLabel(
            final String sceneName, final String trackGuid, final int labelIndex, final String title) {
        Objects.requireNonNull(title, "title");
        return editLabel(sceneName, trackGuid, labelIndex, "Rename Parameter Bookmark", (bookmark, track) -> {
            call(bookmark, AnimationParameterBookmarkMember.LABEL_TITLE_SETTER, title);
            return title.equals(text(call(bookmark, AnimationParameterBookmarkMember.LABEL_TITLE_GETTER)));
        });
    }

    @Override
    public ParameterBookmarkSceneSnapshot updateLabelParameters(
            final String sceneName, final String trackGuid, final int labelIndex, final List<ParameterId> paramIds) {
        Objects.requireNonNull(paramIds, "paramIds");
        return editLabel(
                sceneName, trackGuid, labelIndex, "Update Parameter Bookmark Parameters", (bookmark, track) -> {
                    call(
                            bookmark,
                            AnimationParameterBookmarkMember.LABEL_PARAM_IDS_SETTER,
                            parameterIdList(track, paramIds, trackGuid));
                    return parameterIds(bookmark).equals(paramIdTexts(paramIds));
                });
    }

    @Override
    public ParameterBookmarkSceneSnapshot updateLabelPosition(
            final String sceneName,
            final String trackGuid,
            final int labelIndex,
            final ParameterBookmarkPosition position) {
        Objects.requireNonNull(position, "position");
        return editLabel(sceneName, trackGuid, labelIndex, "Move Parameter Bookmark Label", (bookmark, track) -> {
            applyPosition(bookmark, position);
            return position.equals(labelSnapshot(labelIndex, bookmark).position());
        });
    }

    @Override
    public ParameterBookmarkSceneSnapshot deleteLabel(
            final String sceneName, final String trackGuid, final int labelIndex) {
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(sceneName);
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object rawGuid = requireTrackGuid(sceneSource, trackGuid);
            final Object trackSource = requireCarrierTrack(sceneSource, rawGuid, trackGuid);
            requireLabelHandler(trackSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object labelSet = requireLabelSet(trackSource, trackGuid);
            final Object bookmark = requireLabel(carrierTrackSet, trackSource, rawGuid, trackGuid, labelIndex);
            write(
                    sceneDocument,
                    undoableTargets(sceneSource, trackSource),
                    UNDO_LABEL_PREFIX + "Delete Parameter Bookmark",
                    () -> {
                        list(call(labelSet, AnimationParameterBookmarkMember.LABEL_SET_LABELS_GETTER))
                                .remove(bookmark);
                        call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_REMOVE_LABEL_METHOD, bookmark);
                        if (list(call(
                                        carrierTrackSet,
                                        AnimationParameterBookmarkMember.CARRIER_TRACK_LABELS_METHOD,
                                        rawGuid))
                                .isEmpty()) {
                            call(
                                    carrierTrackSet,
                                    AnimationParameterBookmarkMember.CARRIER_REMOVE_TRACK_METHOD,
                                    rawGuid);
                        }
                    },
                    () -> !labelObjects(carrierTrackSet, trackSource, rawGuid).contains(bookmark));
            return project(sceneDocument);
        });
    }

    @Override
    public ParameterBookmarkSceneSnapshot moveLabel(
            final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(sceneName);
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object rawGuid = requireTrackGuid(sceneSource, trackGuid);
            final Object trackSource = requireCarrierTrack(sceneSource, rawGuid, trackGuid);
            requireLabelHandler(trackSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final List<Object> labels = labelObjects(carrierTrackSet, trackSource, rawGuid);
            requireElementIndex(labels.size(), fromIndex, "Parameter bookmark", trackGuid);
            requireElementIndex(labels.size(), toIndex, "Parameter bookmark", trackGuid);
            final Object moved = labels.get(fromIndex);
            final Object anchor = labels.get(toIndex);
            write(
                    sceneDocument,
                    undoableTargets(sceneSource, trackSource),
                    UNDO_LABEL_PREFIX + "Reorder Parameter Bookmark",
                    () -> {
                        if (moved != anchor) {
                            call(
                                    carrierTrackSet,
                                    AnimationParameterBookmarkMember.CARRIER_LABEL_CHANGE_ORDER_METHOD,
                                    moved,
                                    anchor);
                        }
                    },
                    () -> labelObjects(carrierTrackSet, trackSource, rawGuid).indexOf(moved) == toIndex);
            return project(sceneDocument);
        });
    }

    @Override
    public ParameterBookmarkSceneSnapshot moveCarrierTrack(
            final String sceneName, final String trackGuid, final int toIndex) {
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(sceneName);
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object rawGuid = requireTrackGuid(sceneSource, trackGuid);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final List<Object> sorted =
                    list(call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_SORTED_TRACKS_GETTER));
            if (indexOfGuid(sorted, rawGuid) < 0) {
                throw new IllegalArgumentException("Track '" + trackGuid
                        + "' is not registered in the scene's parameter bookmark carrier tracks.");
            }
            requireElementIndex(sorted.size(), toIndex, "Carrier track", trackGuid);
            final Object anchor = sorted.get(toIndex);
            write(
                    sceneDocument,
                    List.of(carrierTrackSet),
                    UNDO_LABEL_PREFIX + "Reorder Parameter Bookmark Track",
                    () -> {
                        if (!sameGuid(anchor, rawGuid)) {
                            call(
                                    carrierTrackSet,
                                    AnimationParameterBookmarkMember.CARRIER_TRACK_CHANGE_ORDER_METHOD,
                                    rawGuid,
                                    anchor);
                        }
                    },
                    () -> indexOfGuid(
                                    list(call(
                                            carrierTrackSet,
                                            AnimationParameterBookmarkMember.CARRIER_SORTED_TRACKS_GETTER)),
                                    rawGuid)
                            == toIndex);
            return project(sceneDocument);
        });
    }

    @Override
    public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(request.sceneName());
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object sourceGuid = requireTrackGuid(sceneSource, request.sourceTrackGuid());
            final Object sourceTrack = requireCarrierTrack(sceneSource, sourceGuid, request.sourceTrackGuid());
            requireLabelHandler(sourceTrack);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final List<Object> sourceLabels = labelObjects(carrierTrackSet, sourceTrack, sourceGuid);
            final List<Object> selected = new ArrayList<>();
            if (request.labelIndices().isEmpty()) {
                selected.addAll(sourceLabels);
            } else {
                for (final Integer index : request.labelIndices()) {
                    requireElementIndex(
                            sourceLabels.size(),
                            Objects.requireNonNull(index, "labelIndex"),
                            "Parameter bookmark",
                            request.sourceTrackGuid());
                    selected.add(sourceLabels.get(index));
                }
            }
            if (request.targetTrackGuids().isEmpty()) {
                throw new IllegalArgumentException("Parameter bookmark copy requires at least one target track.");
            }
            final List<Object[]> targets = new ArrayList<>();
            for (final String targetTrackGuid : request.targetTrackGuids()) {
                final Object targetGuid = requireTrackGuid(sceneSource, targetTrackGuid);
                final Object targetTrack = requireCarrierTrack(sceneSource, targetGuid, targetTrackGuid);
                requireLabelHandler(targetTrack);
                targets.add(new Object[] {targetGuid, targetTrackGuid, targetTrack});
            }
            final List<Object> undoTargets = new ArrayList<>();
            final Set<Object> seenTargets = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (final Object[] target : targets) {
                for (final Object undoTarget : undoableTargets(sceneSource, target[2])) {
                    if (seenTargets.add(undoTarget)) {
                        undoTargets.add(undoTarget);
                    }
                }
            }
            final List<ParameterBookmarkCopyTarget> results = new ArrayList<>();
            final List<Object[]> appendedByTarget = new ArrayList<>();
            write(
                    sceneDocument,
                    undoTargets,
                    UNDO_LABEL_PREFIX + "Copy Parameter Bookmarks",
                    () -> {
                        results.clear();
                        appendedByTarget.clear();
                        for (final Object[] target : targets) {
                            final List<Object> appended = new ArrayList<>();
                            final ParameterBookmarkCopyTarget result = copyToTrack(
                                    carrierTrackSet,
                                    target[0],
                                    (String) target[1],
                                    target[2],
                                    selected,
                                    request.conflictPolicy(),
                                    appended);
                            results.add(result);
                            appendedByTarget.add(new Object[] {target[0], target[2], appended});
                        }
                    },
                    () -> {
                        for (final Object[] entry : appendedByTarget) {
                            // entry[2] holds the List<Object> this same pass appended, so the
                            // erased Object element casts back to that exact host label list.
                            @SuppressWarnings("unchecked")
                            final List<Object> appended = (List<Object>) entry[2];
                            if (!labelObjects(carrierTrackSet, entry[1], entry[0])
                                    .containsAll(appended)) {
                                return false;
                            }
                        }
                        return true;
                    });
            int copiedCount = 0;
            int skippedCount = 0;
            for (final ParameterBookmarkCopyTarget result : results) {
                copiedCount += result.copiedTitles().size();
                skippedCount += result.skippedReasons().size();
            }
            return new ParameterBookmarkCopyResult(copiedCount, skippedCount, results);
        });
    }

    private ParameterBookmarkCopyTarget copyToTrack(
            final Object carrierTrackSet,
            final Object targetGuid,
            final String targetTrackGuid,
            final Object targetTrack,
            final List<Object> sourceLabels,
            final ParameterBookmarkConflictPolicy policy,
            final List<Object> appended) {
        final Set<String> modelParameterIds = modelParameterIds(targetTrack);
        final List<String> copiedTitles = new ArrayList<>();
        final List<String> skippedReasons = new ArrayList<>();
        final Set<String> missingParameters = new LinkedHashSet<>();
        ensureCarrierTrack(carrierTrackSet, targetGuid);
        final Object labelSet = ensureLabelSet(targetTrack);
        final List<Object> existing = new ArrayList<>(labelObjects(carrierTrackSet, targetTrack, targetGuid));
        for (final Object sourceLabel : sourceLabels) {
            final Object copy =
                    call(sourceLabel, AnimationParameterBookmarkMember.LABEL_DEEP_COPY_METHOD, (Object) null);
            if (copy == null) {
                throw new IllegalStateException("Cubism returned no copied parameter bookmark.");
            }
            call(copy, AnimationParameterBookmarkMember.LABEL_OWNER_TRACK_SETTER, targetGuid);
            final String title = text(call(copy, AnimationParameterBookmarkMember.LABEL_TITLE_GETTER));
            final List<Object> retainedParameters = new ArrayList<>();
            for (final Object parameter : list(call(copy, AnimationParameterBookmarkMember.LABEL_PARAM_IDS_GETTER))) {
                if (parameter == null) {
                    continue;
                }
                final String parameterText = idText(parameter);
                if (modelParameterIds.contains(parameterText)) {
                    retainedParameters.add(host.construct(parameterIdClass, parameterText));
                } else {
                    missingParameters.add(parameterText);
                }
            }
            call(
                    copy,
                    AnimationParameterBookmarkMember.LABEL_PARAM_IDS_SETTER,
                    host.construct(parameterIdListClass, retainedParameters));
            if (!retainedParameters.isEmpty() && holdsSameParameters(existing, copy)) {
                if (policy == ParameterBookmarkConflictPolicy.SKIP_DUPLICATE_PARAMETERS) {
                    skippedReasons.add("duplicate parameter set: " + title);
                    continue;
                }
            }
            if (policy == ParameterBookmarkConflictPolicy.OVERWRITE_SAME_TITLE) {
                final Object sameTitle = findByTitle(existing, title);
                if (sameTitle != null) {
                    call(
                            sameTitle,
                            AnimationParameterBookmarkMember.LABEL_PARAM_IDS_SETTER,
                            host.construct(parameterIdListClass, retainedParameters));
                    copiedTitles.add(title);
                    continue;
                }
            }
            list(call(labelSet, AnimationParameterBookmarkMember.LABEL_SET_LABELS_GETTER))
                    .add(copy);
            call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_ADD_LABEL_METHOD, copy);
            existing.add(copy);
            appended.add(copy);
            copiedTitles.add(title);
        }
        return new ParameterBookmarkCopyTarget(
                targetTrackGuid, copiedTitles, skippedReasons, asParameterIds(missingParameters));
    }

    private ParameterBookmarkSceneSnapshot editLabel(
            final String sceneName,
            final String trackGuid,
            final int labelIndex,
            final String editName,
            final LabelEdit edit) {
        return EditorHostThread.dispatch(WRITE_OPERATION, () -> {
            final Object sceneDocument = requireSceneDocument(sceneName);
            final Object sceneSource = requireSceneSource(sceneDocument);
            final Object rawGuid = requireTrackGuid(sceneSource, trackGuid);
            final Object trackSource = requireCarrierTrack(sceneSource, rawGuid, trackGuid);
            requireLabelHandler(trackSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object bookmark = requireLabel(carrierTrackSet, trackSource, rawGuid, trackGuid, labelIndex);
            final boolean[] applied = new boolean[1];
            write(
                    sceneDocument,
                    undoableTargets(sceneSource, trackSource),
                    UNDO_LABEL_PREFIX + editName,
                    () -> applied[0] = edit.apply(bookmark, trackSource),
                    () -> applied[0]);
            return project(sceneDocument);
        });
    }

    /** One bookmark mutation whose postcondition is asserted before the edit mode commits. */
    @FunctionalInterface
    private interface LabelEdit {

        /**
         * Applies one bookmark mutation.
         *
         * @param bookmark the resolved host bookmark object
         * @param trackSource the host track that owns the bookmark
         * @return whether the mutation reached its postcondition
         */
        boolean apply(Object bookmark, Object trackSource);
    }

    // ------------------------------------------------------------------
    // write envelope
    // ------------------------------------------------------------------

    private void write(
            final Object sceneDocument,
            final List<Object> undoTargets,
            final String label,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        Objects.requireNonNull(verifyApplied, "verifyApplied");
        EditorHostThread.requireHostThread(WRITE_OPERATION);
        final Object editMode = call(sceneDocument, AnimationParameterBookmarkMember.SCENE_DOC_EDIT_MODE_GETTER);
        if (editMode == null) {
            throw new IllegalStateException("Cubism animation scene edit mode is unavailable: " + label);
        }
        final Object completePack =
                call(sceneDocument, AnimationParameterBookmarkMember.SCENE_DOC_COMPLETE_PACK_GETTER);
        final Object edit = call(editMode, AnimationParameterBookmarkMember.EDIT_MODE_BEGIN_METHOD, label);
        boolean undoAdmitted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            for (final Object undoTarget : undoTargets) {
                final Object undo = host.construct(simpleUndoClass, label, undoTarget, null);
                final Object accepted =
                        call(edit, AnimationParameterBookmarkMember.GROUP_UNDO_ADD_METHOD, undo, Boolean.TRUE);
                if (!Boolean.TRUE.equals(accepted)) {
                    throw new IllegalStateException("Cubism rejected the parameter bookmark Undo entry: " + label);
                }
                undoAdmitted = true;
            }
            mutation.run();
            if (!verifyApplied.getAsBoolean()) {
                throw new IllegalStateException("Animator parameter bookmark postcondition failed: " + label);
            }
            if (completePack != null) {
                call(completePack, AnimationParameterBookmarkMember.COMPLETE_PACK_UPDATE_METHOD);
                call(completePack, AnimationParameterBookmarkMember.COMPLETE_PACK_REPAINT_METHOD, Boolean.TRUE);
            }
            call(sceneDocument, AnimationParameterBookmarkMember.SCENE_DOC_UPDATE_MODIFIED_METHOD);
            completed = true;
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            finishEdit(editMode, edit, label, completed, undoAdmitted, primaryFailure);
        }
    }

    private void finishEdit(
            final Object editMode,
            final Object edit,
            final String label,
            final boolean completed,
            final boolean undoAdmitted,
            final Throwable primaryFailure) {
        Throwable cleanupFailure = null;
        if (!completed && undoAdmitted) {
            try {
                call(edit, AnimationParameterBookmarkMember.GROUP_UNDO_UNDO_METHOD);
            } catch (Throwable rollbackFailure) {
                // @containment-exempt: edit-mode end must run before rethrowing with fatal error prioritized
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, rollbackFailure);
            }
        }
        try {
            call(editMode, AnimationParameterBookmarkMember.EDIT_MODE_END_METHOD, Boolean.valueOf(!completed), null);
        } catch (Throwable endFailure) {
            // @containment-exempt: cleanup failure merged with fatal error prioritized before rethrow
            cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, endFailure);
        }
        if (cleanupFailure != null) {
            if (primaryFailure != null) {
                final Throwable merged = FatalErrors.mergeForCleanup(primaryFailure, cleanupFailure);
                if (merged != primaryFailure) {
                    throw FatalErrors.propagate(merged);
                }
            } else if (cleanupFailure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            } else if (cleanupFailure instanceof Error error) {
                throw error;
            } else {
                throw new IllegalStateException("Parameter bookmark rollback failed: " + label, cleanupFailure);
            }
        }
    }

    // ------------------------------------------------------------------
    // host navigation
    // ------------------------------------------------------------------

    private Object requireSceneDocument(final String sceneName) {
        final Object appController = host.callStatic(
                appControllerClass, symbol(AnimationParameterBookmarkMember.APP_CONTROLLER_INSTANCE_METHOD));
        if (appController == null) {
            throw new IllegalStateException("The Cubism Editor application controller is unavailable.");
        }
        if (sceneName == null || sceneName.isBlank()) {
            final Object current = call(appController, AnimationParameterBookmarkMember.APP_CONTROLLER_DOCUMENT_GETTER);
            if (sceneDocumentClass.isInstance(current)) {
                return current;
            }
            final List<Object> documents = allSceneDocuments(appController);
            if (documents.isEmpty()) {
                throw new IllegalStateException("The active Cubism project has no animation scene.");
            }
            return documents.get(0);
        }
        for (final Object sceneDocument : allSceneDocuments(appController)) {
            final Object sceneSource = requireSceneSource(sceneDocument);
            if (sceneName.equals(text(call(sceneSource, AnimationParameterBookmarkMember.SCENE_NAME_GETTER)))) {
                return sceneDocument;
            }
        }
        throw new IllegalArgumentException("No animation scene named '" + sceneName + "' is open.");
    }

    private List<Object> allSceneDocuments() {
        final Object appController = host.callStatic(
                appControllerClass, symbol(AnimationParameterBookmarkMember.APP_CONTROLLER_INSTANCE_METHOD));
        if (appController == null) {
            throw new IllegalStateException("The Cubism Editor application controller is unavailable.");
        }
        return allSceneDocuments(appController);
    }

    private List<Object> allSceneDocuments(final Object appController) {
        final List<Object> sceneDocuments = new ArrayList<>();
        final Object project = call(appController, AnimationParameterBookmarkMember.APP_CONTROLLER_PROJECT_GETTER);
        if (project == null) {
            return sceneDocuments;
        }
        for (final Object child : list(call(project, AnimationParameterBookmarkMember.PROJECT_CHILDREN_GETTER))) {
            if (!animationContentClass.isInstance(child)) {
                continue;
            }
            for (final Object sceneDocument :
                    list(call(child, AnimationParameterBookmarkMember.ANIMATION_CONTENT_SCENE_DOCS_GETTER))) {
                if (sceneDocumentClass.isInstance(sceneDocument)) {
                    sceneDocuments.add(sceneDocument);
                }
            }
        }
        return sceneDocuments;
    }

    private Object requireSceneSource(final Object sceneDocument) {
        final Object sceneSource = call(sceneDocument, AnimationParameterBookmarkMember.SCENE_DOC_SCENE_SOURCE_GETTER);
        if (sceneSource == null) {
            throw new IllegalStateException("Cubism animation scene source is unavailable.");
        }
        return sceneSource;
    }

    private Object requireTrackGuid(final Object sceneSource, final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank.");
        }
        for (final Object trackSource :
                list(call(sceneSource, AnimationParameterBookmarkMember.SCENE_ALL_TRACKS_GETTER))) {
            if (trackSource == null) {
                continue;
            }
            final Object rawGuid = call(trackSource, AnimationParameterBookmarkMember.TRACK_GUID_GETTER);
            if (rawGuid != null && trackGuid.equals(guidText(rawGuid))) {
                return rawGuid;
            }
        }
        throw new IllegalArgumentException("No animation track carries guid '" + trackGuid + "' in this scene.");
    }

    private Object requireCarrierTrack(final Object sceneSource, final Object trackGuid, final String trackGuidText) {
        final Object trackSource =
                call(sceneSource, AnimationParameterBookmarkMember.SCENE_TRACK_SOURCE_METHOD, trackGuid);
        if (trackSource == null) {
            throw new IllegalArgumentException("No animation track carries guid '" + trackGuidText + "'.");
        }
        if (!holderClass.isInstance(trackSource)
                || !(modelTrackClass.isInstance(trackSource) || moc3TrackClass.isInstance(trackSource))) {
            throw new IllegalArgumentException("Track '" + trackGuidText
                    + "' is not a LIVE2D_MODEL or MOC3 track; parameter bookmarks are unsupported on this track kind.");
        }
        return trackSource;
    }

    private void requireLabelHandler(final Object trackSource) {
        final Object handler = call(trackSource, AnimationParameterBookmarkMember.HOLDER_LABEL_HANDLER_GETTER);
        if (handler == null) {
            throw new IllegalStateException("The track's parameter bookmark label handler is unavailable.");
        }
        final String actual = internalName(handler.getClass());
        final String expected = profile.labelHandlerClass();
        if (!expected.equals(actual)) {
            throw new IllegalStateException("The track's parameter bookmark label handler " + actual
                    + " does not match the reviewed " + expected + " binding for Cubism " + profile.version() + '.');
        }
    }

    private Object requireCarrierTrackSet(final Object sceneSource) {
        final Object carrierTrackSet =
                call(sceneSource, AnimationParameterBookmarkMember.SCENE_CARRIER_TRACK_SET_GETTER);
        if (carrierTrackSet == null) {
            throw new IllegalStateException("The animation scene declares no parameter bookmark carrier track set.");
        }
        return carrierTrackSet;
    }

    private Object ensureCarrierTrackSet(final Object sceneSource) {
        final Object existing = call(sceneSource, AnimationParameterBookmarkMember.SCENE_CARRIER_TRACK_SET_GETTER);
        if (existing != null) {
            return existing;
        }
        final Object created = host.construct(carrierTrackSetClass, sceneSource);
        call(sceneSource, AnimationParameterBookmarkMember.SCENE_CARRIER_TRACK_SET_SETTER, created);
        return created;
    }

    private void ensureCarrierTrack(final Object carrierTrackSet, final Object trackGuid) {
        final List<Object> sorted =
                list(call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_SORTED_TRACKS_GETTER));
        if (indexOfGuid(sorted, trackGuid) >= 0) {
            return;
        }
        call(carrierTrackSet, AnimationParameterBookmarkMember.CARRIER_ADD_TRACK_METHOD, trackGuid, sorted.size());
    }

    private Object requireLabelSet(final Object trackSource, final String trackGuid) {
        final Object labelSet = call(trackSource, AnimationParameterBookmarkMember.HOLDER_LABEL_SET_GETTER);
        if (labelSet == null) {
            throw new IllegalArgumentException("Track '" + trackGuid + "' holds no parameter bookmarks.");
        }
        return labelSet;
    }

    private Object ensureLabelSet(final Object trackSource) {
        final Object existing = call(trackSource, AnimationParameterBookmarkMember.HOLDER_LABEL_SET_GETTER);
        if (existing != null) {
            call(existing, AnimationParameterBookmarkMember.LABEL_SET_SETUP_METHOD, trackSource);
            return existing;
        }
        final Object created = host.construct(labelSetClass, trackSource);
        final String setter = modelTrackClass.isInstance(trackSource)
                ? symbol(AnimationParameterBookmarkMember.MODEL_TRACK_LABEL_SET_SETTER)
                : symbol(AnimationParameterBookmarkMember.MOC3_TRACK_LABEL_SET_SETTER);
        host.call(trackSource, setter, created);
        return created;
    }

    private Object requireLabel(
            final Object carrierTrackSet,
            final Object trackSource,
            final Object trackGuid,
            final String trackGuidText,
            final int labelIndex) {
        final List<Object> labels = labelObjects(carrierTrackSet, trackSource, trackGuid);
        requireElementIndex(labels.size(), labelIndex, "Parameter bookmark", trackGuidText);
        return labels.get(labelIndex);
    }

    private ParameterBookmarkSnapshot createdLabel(
            final Object sceneDocument, final String trackGuid, final Object created) {
        final Object sceneSource = requireSceneSource(sceneDocument);
        final Object rawGuid = requireTrackGuid(sceneSource, trackGuid);
        final Object trackSource = requireCarrierTrack(sceneSource, rawGuid, trackGuid);
        final List<Object> labels = labelObjects(requireCarrierTrackSet(sceneSource), trackSource, rawGuid);
        final int index = labels.indexOf(created);
        if (index < 0) {
            throw new IllegalStateException("The created parameter bookmark is absent after the commit.");
        }
        return labelSnapshot(index, created);
    }

    private static void requireElementIndex(
            final int size, final int index, final String what, final String trackGuid) {
        if (index < 0 || index >= size) {
            throw new IllegalArgumentException(
                    what + " index " + index + " is outside 0.." + (size - 1) + " on track '" + trackGuid + "'.");
        }
    }

    // ------------------------------------------------------------------
    // host values
    // ------------------------------------------------------------------

    private List<Object> undoableTargets(final Object sceneSource, final Object trackSource) {
        final List<Object> targets = new ArrayList<>();
        final Object carrierTrackSet =
                call(sceneSource, AnimationParameterBookmarkMember.SCENE_CARRIER_TRACK_SET_GETTER);
        if (carrierTrackSet != null) {
            targets.add(carrierTrackSet);
        }
        final Object labelSet = call(trackSource, AnimationParameterBookmarkMember.HOLDER_LABEL_SET_GETTER);
        if (labelSet != null) {
            targets.add(labelSet);
        }
        targets.add(trackSource);
        return targets;
    }

    private void applyPosition(final Object bookmark, final ParameterBookmarkPosition position) {
        call(bookmark, AnimationParameterBookmarkMember.LABEL_TRACK_POSITION_SETTER, vector(position.trackPosition()));
        call(
                bookmark,
                AnimationParameterBookmarkMember.LABEL_CANVAS_POSITION_SETTER,
                vector(position.canvasPosition()));
        call(bookmark, AnimationParameterBookmarkMember.LABEL_VIEW_POSITION_SETTER, vector(position.viewPosition()));
        final Object windowPosition = host.construct(pointClass);
        call(windowPosition, AnimationParameterBookmarkMember.POINT_X_SETTER, position.windowX());
        call(windowPosition, AnimationParameterBookmarkMember.POINT_Y_SETTER, position.windowY());
        call(bookmark, AnimationParameterBookmarkMember.LABEL_WINDOW_POSITION_SETTER, windowPosition);
    }

    private Object vector(final Point2 point) {
        return host.construct(vectorClass, point.x(), point.y());
    }

    private Point2 vector(final Object hostVector) {
        if (hostVector == null) {
            return new Point2(0F, 0F);
        }
        return new Point2(
                floatValue(call(hostVector, AnimationParameterBookmarkMember.VECTOR_X_GETTER)),
                floatValue(call(hostVector, AnimationParameterBookmarkMember.VECTOR_Y_GETTER)));
    }

    private Object parameterIdList(final Object trackSource, final List<ParameterId> paramIds, final String trackGuid) {
        final List<Object> hostIds = new ArrayList<>(paramIds.size());
        final Set<String> known = modelParameterIds(trackSource);
        for (final ParameterId paramId : paramIds) {
            final String value = Objects.requireNonNull(paramId, "paramId").value();
            if (!known.contains(value)) {
                throw new IllegalArgumentException(
                        "Parameter '" + value + "' does not belong to the model of track '" + trackGuid + "'.");
            }
            hostIds.add(host.construct(parameterIdClass, value));
        }
        return host.construct(parameterIdListClass, hostIds);
    }

    private Set<String> modelParameterIds(final Object trackSource) {
        final Set<String> ids = new LinkedHashSet<>();
        final Object modelSource = call(trackSource, AnimationParameterBookmarkMember.HOLDER_MODEL_SOURCE_GETTER);
        if (modelSource == null) {
            return ids;
        }
        for (final Object parameter :
                list(call(modelSource, AnimationParameterBookmarkMember.MODEL_PARAMETER_LIST_GETTER))) {
            if (parameter == null) {
                continue;
            }
            final Object id = call(parameter, AnimationParameterBookmarkMember.PARAMETER_SOURCE_ID_GETTER);
            if (id != null) {
                ids.add(idText(id));
            }
        }
        return ids;
    }

    private List<String> parameterIds(final Object bookmark) {
        final List<String> ids = new ArrayList<>();
        for (final Object parameterId : list(call(bookmark, AnimationParameterBookmarkMember.LABEL_PARAM_IDS_GETTER))) {
            if (parameterId != null) {
                ids.add(idText(parameterId));
            }
        }
        return ids;
    }

    private boolean holdsSameParameters(final List<Object> existing, final Object candidate) {
        for (final Object bookmark : existing) {
            if (Boolean.TRUE.equals(
                    call(bookmark, AnimationParameterBookmarkMember.LABEL_SAME_PARAM_LIST_METHOD, candidate))) {
                return true;
            }
        }
        return false;
    }

    private Object findByTitle(final List<Object> existing, final String title) {
        for (final Object bookmark : existing) {
            if (title.equals(text(call(bookmark, AnimationParameterBookmarkMember.LABEL_TITLE_GETTER)))) {
                return bookmark;
            }
        }
        return null;
    }

    private int indexOfGuid(final List<Object> trackGuids, final Object trackGuid) {
        for (int index = 0; index < trackGuids.size(); index++) {
            if (sameGuid(trackGuids.get(index), trackGuid)) {
                return index;
            }
        }
        return -1;
    }

    private boolean sameGuid(final Object left, final Object right) {
        if (left == null || right == null) {
            return false;
        }
        return left == right || guidText(left).equals(guidText(right));
    }

    private String guidText(final Object trackGuid) {
        return trackGuid == null ? "" : text(call(trackGuid, AnimationParameterBookmarkMember.GUID_STRING_GETTER));
    }

    private String idText(final Object parameterId) {
        return text(call(parameterId, AnimationParameterBookmarkMember.ID_STRING_GETTER));
    }

    private String symbol(final AnimationParameterBookmarkMember member) {
        return profile.symbol(member);
    }

    private Object call(final Object target, final AnimationParameterBookmarkMember member, final Object... args) {
        return host.call(target, profile.symbol(member), args);
    }

    private static List<String> paramIdTexts(final List<ParameterId> paramIds) {
        final List<String> texts = new ArrayList<>(paramIds.size());
        for (final ParameterId paramId : paramIds) {
            texts.add(Objects.requireNonNull(paramId, "paramId").value());
        }
        return texts;
    }

    private static List<ParameterId> asParameterIds(final Set<String> values) {
        final List<ParameterId> paramIds = new ArrayList<>(values.size());
        for (final String value : values) {
            paramIds.add(new ParameterId(value));
        }
        return paramIds;
    }

    private static String text(final Object value) {
        return value == null ? "" : value.toString();
    }

    private static String internalName(final Class<?> type) {
        return type == null ? "" : type.getName().replace('.', '/');
    }

    private static float floatValue(final Object value) {
        if (value instanceof Number number) {
            return number.floatValue();
        }
        throw new IllegalStateException("Cubism returned a non-numeric coordinate: " + value);
    }

    private static int intValue(final Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Cubism returned a non-numeric window coordinate: " + value);
    }

    // A reflective host getter returns its collection erased; the reviewed member table pins
    // what it holds, and the host instance is handed on unmodified rather than copied.
    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object value) {
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    // ------------------------------------------------------------------
    // reflection
    // ------------------------------------------------------------------

    /** Public-member reflection with per-owner method and constructor caches. */
    private static final class HostReflection {

        private final ClassLoader loader;
        private final Map<String, Class<?>> classes = new ConcurrentHashMap<>();
        private final Map<String, List<Method>> methods = new ConcurrentHashMap<>();
        private final Map<String, List<Constructor<?>>> constructors = new ConcurrentHashMap<>();

        HostReflection(final ClassLoader loader) {
            this.loader = loader;
        }

        Class<?> load(final String internalName) {
            final Class<?> cached = classes.get(internalName);
            if (cached != null) {
                return cached;
            }
            try {
                final Class<?> loaded = Class.forName(internalName.replace('/', '.'), false, loader);
                classes.put(internalName, loaded);
                return loaded;
            } catch (ClassNotFoundException missing) {
                throw new IllegalStateException("Reviewed Cubism host class is missing: " + internalName, missing);
            }
        }

        Object call(final Object target, final String name, final Object... args) {
            final Class<?> owner = target.getClass();
            final String key = owner.getName() + '#' + name + '/' + args.length;
            final List<Method> candidates =
                    methods.computeIfAbsent(key, ignored -> selectMethods(owner, name, args.length));
            for (final Method candidate : candidates) {
                if (matches(candidate.getParameterTypes(), args)) {
                    return invoke(candidate, target, args);
                }
            }
            throw new IllegalStateException(
                    "Reviewed Cubism host signature is missing: " + owner.getName() + '.' + name + '/' + args.length);
        }

        Object callStatic(final Class<?> owner, final String name, final Object... args) {
            final String key = owner.getName() + '#' + name + '/' + args.length;
            final List<Method> candidates =
                    methods.computeIfAbsent(key, ignored -> selectMethods(owner, name, args.length));
            for (final Method candidate : candidates) {
                if (matches(candidate.getParameterTypes(), args)) {
                    return invoke(candidate, null, args);
                }
            }
            throw new IllegalStateException(
                    "Reviewed Cubism host signature is missing: " + owner.getName() + '.' + name + '/' + args.length);
        }

        Object construct(final Class<?> type, final Object... args) {
            final String key = type.getName() + '#' + args.length;
            final List<Constructor<?>> candidates =
                    constructors.computeIfAbsent(key, ignored -> List.of(type.getConstructors()));
            for (final Constructor<?> candidate : candidates) {
                if (matches(candidate.getParameterTypes(), args)) {
                    try {
                        return candidate.newInstance(args);
                    } catch (InvocationTargetException failure) {
                        throw rethrow(failure.getTargetException());
                    } catch (ReflectiveOperationException failure) {
                        throw new IllegalStateException(
                                "Cubism rejected " + type.getName() + " construction.", failure);
                    }
                }
            }
            throw new IllegalStateException(
                    "No reviewed constructor of " + type.getName() + " accepts " + Arrays.toString(args) + '.');
        }

        private static List<Method> selectMethods(final Class<?> owner, final String name, final int arity) {
            final List<Method> selected = new ArrayList<>();
            for (final Method method : owner.getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == arity) {
                    selected.add(method);
                }
            }
            selected.sort((left, right) -> left.toString().compareTo(right.toString()));
            if (selected.isEmpty()) {
                throw new IllegalStateException(
                        "Reviewed Cubism host member is missing: " + owner.getName() + '.' + name);
            }
            return List.copyOf(selected);
        }

        private static boolean matches(final Class<?>[] parameterTypes, final Object[] args) {
            if (parameterTypes.length != args.length) {
                return false;
            }
            for (int index = 0; index < parameterTypes.length; index++) {
                final Object argument = args[index];
                if (argument == null) {
                    if (parameterTypes[index].isPrimitive()) {
                        return false;
                    }
                    continue;
                }
                if (!boxed(parameterTypes[index]).isAssignableFrom(argument.getClass())) {
                    return false;
                }
            }
            return true;
        }

        private static Class<?> boxed(final Class<?> type) {
            if (!type.isPrimitive()) {
                return type;
            }
            if (type == boolean.class) {
                return Boolean.class;
            }
            if (type == int.class) {
                return Integer.class;
            }
            if (type == float.class) {
                return Float.class;
            }
            if (type == double.class) {
                return Double.class;
            }
            if (type == long.class) {
                return Long.class;
            }
            if (type == short.class) {
                return Short.class;
            }
            if (type == byte.class) {
                return Byte.class;
            }
            if (type == char.class) {
                return Character.class;
            }
            return Void.class;
        }

        private static Object invoke(final Method method, final Object target, final Object[] args) {
            try {
                return method.invoke(Modifier.isStatic(method.getModifiers()) ? null : target, args);
            } catch (InvocationTargetException failure) {
                throw rethrow(failure.getTargetException());
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException("Reviewed Cubism host member is not accessible: " + method, failure);
            }
        }

        private static RuntimeException rethrow(final Throwable cause) {
            FatalErrors.rethrowIfFatal(cause);
            if (cause instanceof RuntimeException runtimeException) {
                return runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            return new IllegalStateException("Cubism host call failed.", cause);
        }
    }
}
