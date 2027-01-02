package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Color;
import java.awt.Font;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

/** Track creation, asset binding, text style, and group reordering helpers for timeline projections. */
final class TimelineTrackBindingSupport {

    private TimelineTrackBindingSupport() {}

    /**
     * Rejects a nested scene reference that cannot be resolved inside the same animation document
     * and rejects a scene track that would reference its own containing scene.
     *
     * <p>Both failures would otherwise leave a dangling reference or a reference cycle that the
     * host cannot render or undo predictably.</p>
     */
    static void requireBindableSceneReference(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding) {
        if (kind != AnimationTrackKind.SCENE || !(binding instanceof AnimationTrackAssetBinding.SceneReference ref)) {
            return;
        }
        final String targetSceneGuid = ref.sceneGuid();
        final String ownerSceneGuid = core.guidValue(
                core.handles().sceneMovie().sceneSourceGuid().invoke(sceneSource), "Editor animation scene guid");
        if (targetSceneGuid.equals(ownerSceneGuid)) {
            throw new IllegalArgumentException(
                    "A nested scene track cannot reference its own scene: " + targetSceneGuid);
        }
        for (Object sceneDocument : core.list(
                core.handles().sceneMovie().animationFileContentSceneDocs().invoke(fileContent),
                "Editor animation scene documents")) {
            if (!core.handles().sceneMovie().sceneDocumentClass().isInstance(sceneDocument)) {
                continue;
            }
            final Object candidate =
                    core.handles().sceneMovie().sceneDocumentSceneSource().invoke(sceneDocument);
            if (candidate == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.handles().sceneMovie().sceneSourceGuid().invoke(candidate), "Editor animation scene guid");
            if (targetSceneGuid.equals(candidateGuid)) {
                return;
            }
        }
        throw new IllegalArgumentException("Animation scene not found in this document: " + targetSceneGuid);
    }

    static void validateTrackAssetBinding(final AnimationTrackKind kind, final AnimationTrackAssetBinding binding) {
        switch (kind) {
            case SOUND, IMAGE, GUIDE_IMAGE, LIVE2D_MODEL, MOC3 -> {
                if (!(binding instanceof AnimationTrackAssetBinding.FileAsset)) {
                    throw new IllegalArgumentException("Track kind " + kind + " requires a FileAsset binding.");
                }
            }
            case TEXT -> {
                if (!(binding instanceof AnimationTrackAssetBinding.TextAsset)) {
                    throw new IllegalArgumentException("Track kind TEXT requires a TextAsset binding.");
                }
            }
            case SCENE -> {
                if (!(binding instanceof AnimationTrackAssetBinding.SceneReference)) {
                    throw new IllegalArgumentException("Track kind SCENE requires a SceneReference binding.");
                }
            }
            case GROUP, OTHER ->
                throw new IllegalArgumentException("Track kind " + kind + " does not support asset binding.");
        }
    }

    static File resolveBindingFile(final AnimationTrackAssetBinding binding) {
        if (binding instanceof AnimationTrackAssetBinding.FileAsset fileAsset) {
            final Path path = EditorTrackAssetGrantBridge.resolveReadFile(fileAsset.file());
            if (path == null) {
                throw new IllegalArgumentException(
                        "File grant is invalid, revoked, wrong mode, or not a readable regular file.");
            }
            return path.toFile();
        }
        return null;
    }

    static void applyTrackAssetBinding(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final Object trackSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding,
            final File resolvedFile,
            final boolean isInitialBinding) {
        switch (kind) {
            case SOUND -> {
                final Object resource = core.handles()
                        .animation()
                        .newResourceLinkedSoundCreate()
                        .construct(resolvedFile);
                final Object movieInfo = sceneMovieInfo(core, sceneSource);
                if (isInitialBinding
                        || core.handles().trackCurve().trackSourceSoundEffect().invoke(trackSource) == null) {
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackCurve().trackSoundSetMovie().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackCurve().trackSoundReplaceResource().invoke(trackSource, resource);
                    final Object rawDuration = core.handles()
                            .trackCurve()
                            .trackSoundResourceDuration()
                            .invoke(trackSource, movieInfo);
                    if (rawDuration instanceof Integer duration && duration > 0) {
                        core.handles().trackCurve().trackSourceSetDuration().invoke(trackSource, duration);
                    }
                }
            }
            case IMAGE -> {
                final Object resource = core.handles()
                        .animation()
                        .newResourceLinkedImageCreate()
                        .construct(resolvedFile);
                if (isInitialBinding
                        || core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackCurve().trackImageSetImage().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackCurve().trackImageReplaceResource().invoke(trackSource, resource);
                }
            }
            case GUIDE_IMAGE -> {
                final Object resource = core.handles()
                        .animation()
                        .newResourceLinkedGuideImagesCreate()
                        .construct(resolvedFile);
                if (isInitialBinding
                        || core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles()
                            .trackCurve()
                            .trackGuideImageSetGuideImages()
                            .invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackCurve().trackGuideImageReplaceResource().invoke(trackSource, resource);
                }
                ensureGuideImageEffect(core, trackSource);
            }
            case LIVE2D_MODEL -> {
                final Object resource = core.handles()
                        .animation()
                        .newResourceLinkedModelCreate()
                        .construct(resolvedFile);
                core.handles().trackCurve().trackModelSetModel().invoke(trackSource, resource);
            }
            case MOC3 -> {
                final Object resource =
                        core.handles().animation().newResourceLinkedMoc3Create().construct(resolvedFile);
                core.handles().trackCurve().trackMoc3SetMoc3().invoke(trackSource, resource);
            }
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final String text = textAsset.text();
                final Object existingLayer =
                        core.handles().trackCurve().trackTextTextLayer().invoke(trackSource);
                final boolean hasVisual =
                        core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null;
                if (isInitialBinding || existingLayer == null || !hasVisual) {
                    final Object layer =
                            core.handles().sceneMovie().textLayerCreateSample().invokeStatic(text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(core, layer, textAsset.style().get());
                    }
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackCurve().trackTextSetTextLayer().invoke(trackSource, layer);
                    core.handles().trackCurve().trackTextSetLayout().invoke(trackSource, movieInfo, center);
                } else {
                    core.handles().sceneMovie().textLayerSetText().invoke(existingLayer, text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(
                                core, existingLayer, textAsset.style().get());
                    } else {
                        core.handles().sceneMovie().textLayerSetDirty().invoke(existingLayer);
                    }
                    core.handles().trackCurve().trackSourceSetDirty().invoke(trackSource);
                }
            }
            case SCENE -> {
                final AnimationTrackAssetBinding.SceneReference sceneReference =
                        (AnimationTrackAssetBinding.SceneReference) binding;
                final String targetSceneGuid = sceneReference.sceneGuid();
                final Object sceneGuid =
                        core.handles().animation().newSceneGuidFromString().construct(targetSceneGuid);
                core.handles()
                        .trackCurve()
                        .trackSceneReplaceScene()
                        .invoke(trackSource, sceneGuid, sceneReference.resetEffects());
            }
            case GROUP, OTHER ->
                throw new IllegalArgumentException("Track kind " + kind + " does not support asset binding.");
        }
    }

    static boolean verifyTrackAssetBinding(
            final EditorTimelineAccessCore core,
            final Object trackSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding) {
        return switch (kind) {
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final Object textLayer =
                        core.handles().trackCurve().trackTextTextLayer().invoke(trackSource);
                final Object visualEffect =
                        core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource);
                yield core.handles().trackCurve().trackTextClass().isInstance(trackSource)
                        && visualEffect != null
                        && textLayer != null
                        && textAsset
                                .text()
                                .equals(core.handles()
                                        .sceneMovie()
                                        .textLayerText()
                                        .invoke(textLayer))
                        && (textAsset.style().isEmpty()
                                || matchesTextStyle(
                                        core, textLayer, textAsset.style().get()));
            }
            case SCENE -> {
                final String expectedSceneGuid = ((AnimationTrackAssetBinding.SceneReference) binding).sceneGuid();
                final Object rawGuid = core.handles()
                        .trackCurve()
                        .trackSceneResourceSceneGuid()
                        .invoke(trackSource);
                yield rawGuid != null
                        && expectedSceneGuid.equals(core.guidValue(rawGuid, "Editor animation track scene guid"));
            }
            case LIVE2D_MODEL ->
                core.handles().trackCurve().trackModelClass().isInstance(trackSource)
                        && core.handles().trackCurve().trackModelModel().invoke(trackSource) != null;
            case MOC3 ->
                core.handles().trackCurve().trackMoc3Class().isInstance(trackSource)
                        && core.handles().trackCurve().trackSourceGuid().invoke(trackSource) != null;
            case SOUND ->
                core.handles().trackCurve().trackSoundClass().isInstance(trackSource)
                        && core.handles().trackCurve().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackCurve().trackSourceSoundEffect().invoke(trackSource) != null;
            case IMAGE ->
                core.handles().trackCurve().trackImageClass().isInstance(trackSource)
                        && core.handles().trackCurve().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null;
            case GUIDE_IMAGE ->
                core.handles().trackCurve().trackGuideImageClass().isInstance(trackSource)
                        && core.handles().trackCurve().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles()
                                        .trackCurve()
                                        .trackGuideImageGuideImageEffect()
                                        .invoke(trackSource)
                                != null;
            case GROUP, OTHER -> false;
        };
    }

    static boolean verifyTrackDefaultInvariants(
            final EditorTimelineAccessCore core, final Object trackSource, final AnimationTrackKind kind) {
        return switch (kind) {
            case IMAGE ->
                core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles()
                                                .trackCurve()
                                                .trackSourceDuration()
                                                .invoke(trackSource),
                                        "Editor animation image track duration")
                                > 0;
            case SOUND ->
                core.handles().trackCurve().trackSourceSoundEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles()
                                                .trackCurve()
                                                .trackSourceDuration()
                                                .invoke(trackSource),
                                        "Editor animation sound track duration")
                                > 0;
            case TEXT ->
                core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackCurve().trackTextTextLayer().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles()
                                                .trackCurve()
                                                .trackSourceDuration()
                                                .invoke(trackSource),
                                        "Editor animation text track duration")
                                > 0;
            case GUIDE_IMAGE ->
                core.handles().trackCurve().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles()
                                        .trackCurve()
                                        .trackGuideImageGuideImageEffect()
                                        .invoke(trackSource)
                                != null
                        && core.intValue(
                                        core.handles()
                                                .trackCurve()
                                                .trackSourceDuration()
                                                .invoke(trackSource),
                                        "Editor animation guide image track duration")
                                > 0;
            case GROUP, LIVE2D_MODEL, MOC3, SCENE -> true;
            case OTHER -> false;
        };
    }

    static void applyTextStyleToLayer(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle style) {
        core.handles().sceneMovie().textLayerSetFontSize().invoke(textLayer, style.fontSize());
        final Font font = new Font(style.fontName(), style.fontStyle(), Math.max(1, Math.round(style.fontSize())));
        core.handles().sceneMovie().textLayerSetFont().invoke(textLayer, font);
        core.handles().sceneMovie().textLayerSetFillColor().invoke(textLayer, createLdColor(core, style.fillColor()));
        core.handles().sceneMovie().textLayerSetDrawColor().invoke(textLayer, createLdColor(core, style.strokeColor()));
        core.handles().sceneMovie().textLayerSetStrokeWidth().invoke(textLayer, style.strokeWidth());
        core.handles().sceneMovie().textLayerSetLineFeed().invoke(textLayer, style.lineFeed());
        core.handles().sceneMovie().textLayerSetVerticalLine().invoke(textLayer, style.verticalLine());
        core.handles()
                .sceneMovie()
                .textLayerSetTextAlign()
                .invoke(textLayer, style.textAlign().hostCode());
        core.handles().sceneMovie().textLayerSetCap().invoke(textLayer, style.cap());
        core.handles().sceneMovie().textLayerSetJoin().invoke(textLayer, style.join());
        core.handles().sceneMovie().textLayerSetMiterLimit().invoke(textLayer, style.miterLimit());
        core.handles().sceneMovie().textLayerSetDirty().invoke(textLayer);
    }

    static boolean matchesTextStyle(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle expected) {
        final AnimationTextStyle actual = EditorAnimationTimelineAccess.readTextStyle(core, textLayer);
        return expected.fontName().equals(actual.fontName())
                && expected.fontStyle() == actual.fontStyle()
                && Float.compare(expected.fontSize(), actual.fontSize()) == 0
                && colorsMatchQuantized(expected.fillColor(), actual.fillColor())
                && colorsMatchQuantized(expected.strokeColor(), actual.strokeColor())
                && Float.compare(expected.strokeWidth(), actual.strokeWidth()) == 0
                && Float.compare(expected.lineFeed(), actual.lineFeed()) == 0
                && expected.verticalLine() == actual.verticalLine()
                && expected.textAlign() == actual.textAlign()
                && expected.cap() == actual.cap()
                && expected.join() == actual.join()
                && Float.compare(expected.miterLimit(), actual.miterLimit()) == 0;
    }

    static Object createLdColor(final EditorTimelineAccessCore core, final Color color) {
        return core.handles()
                .animation()
                .newLdColorCreateRgba()
                .construct(
                        quantizeChannel(color.red()),
                        quantizeChannel(color.green()),
                        quantizeChannel(color.blue()),
                        quantizeChannel(color.alpha()));
    }

    static boolean colorsMatchQuantized(final Color expected, final Color actual) {
        return quantizeChannel(expected.red()) == quantizeChannel(actual.red())
                && quantizeChannel(expected.green()) == quantizeChannel(actual.green())
                && quantizeChannel(expected.blue()) == quantizeChannel(actual.blue())
                && quantizeChannel(expected.alpha()) == quantizeChannel(actual.alpha());
    }

    static int quantizeChannel(final float channel) {
        return Math.max(0, Math.min(255, Math.round(channel * 255.0f)));
    }

    static Object sceneMovieInfo(final EditorTimelineAccessCore core, final Object sceneSource) {
        final Object info = core.handles().sceneMovie().sceneSourceMovieInfo().invoke(sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    static Object sceneCenter(final EditorTimelineAccessCore core, final Object movieInfo) {
        final Object center = core.handles().sceneMovie().movieInfoCenter().invoke(movieInfo);
        core.requireInstance("cubism.editor-model.vector2.class", center, "Editor animation scene center is invalid.");
        return center;
    }

    static int defaultTrackDurationFrames(final EditorTimelineAccessCore core, final Object movieInfo) {
        final double fps = core.doubleValue(
                core.handles().sceneMovie().movieInfoFps().invoke(movieInfo), "Editor animation scene fps");
        return Math.max(1, (int) Math.round(fps));
    }

    static void setupDefaultVisualHandler(
            final EditorTimelineAccessCore core, final Object trackSource, final Object sceneSource) {
        final Object movieInfo = sceneMovieInfo(core, sceneSource);
        final Object center = sceneCenter(core, movieInfo);
        final Object zero = core.handles().animation().newVector2Create().construct(0.0f, 0.0f);
        final Object one = core.handles().animation().newVector2Create().construct(1.0f, 1.0f);
        core.handles().trackCurve().trackSourceSetupVisualHandler().invoke(trackSource, center, zero, one);
    }

    static void ensureGuideImageEffect(final EditorTimelineAccessCore core, final Object trackSource) {
        final Object existing =
                core.handles().trackCurve().trackGuideImageGuideImageEffect().invoke(trackSource);
        if (existing != null) {
            return;
        }
        final Object effect =
                core.handles().animation().newEffectGuideImageDefaultCreate().construct(trackSource);
        core.handles().trackCurve().trackGuideImageSetGuideImageEffect().invoke(trackSource, effect);
        final Object effectManager =
                core.handles().trackCurve().trackSourceEffectManager().invoke(trackSource);
        if (effectManager != null) {
            core.handles().trackCurve().effectManagerAddEffect().invoke(effectManager, effect);
        }
    }

    static boolean containsTrack(
            final EditorTimelineAccessCore core, final Object groupTrack, final Object targetTrack) {
        final String targetGuid = core.guidValue(
                core.handles().trackCurve().trackSourceGuid().invoke(targetTrack), "Editor animation track guid");
        return findDirectChildByGuid(core, groupTrack, targetGuid) != null;
    }

    static Object createTrack(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final AnimationTrackKind kind,
            final String trackName,
            final boolean forBoundCreation) {
        return switch (kind) {
            case GROUP -> {
                final Object trackGuid =
                        core.handles().animation().newTrackGuidCreate().construct();
                yield core.handles().animation().newTrackGroupCreate().construct(sceneSource, trackName, trackGuid);
            }
            case LIVE2D_MODEL ->
                core.handles().animation().newTrackModelCreate().construct(sceneSource, trackName);
            case MOC3 -> core.handles().animation().newTrackMoc3Create().construct(sceneSource, trackName);
            case SCENE ->
                initializeSimpleTrack(
                        core, sceneSource, core.handles().animation().newTrackSceneCreate(), trackName);
            case IMAGE -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, core.handles().animation().newTrackImageCreate(), trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    core.handles()
                            .trackCurve()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case GUIDE_IMAGE -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, core.handles().animation().newTrackGuideImageCreate(), trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    final Object emptyResource = core.handles()
                            .animation()
                            .newResourceLinkedGuideImagesCreateEmpty()
                            .construct();
                    core.handles().trackCurve().trackGuideImageReplaceResource().invoke(track, emptyResource);
                    ensureGuideImageEffect(core, track);
                    core.handles()
                            .trackCurve()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case TEXT -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, core.handles().animation().newTrackTextCreate(), trackName);
                if (!forBoundCreation) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    final Object textLayer =
                            core.handles().sceneMovie().textLayerCreateSample().invokeStatic("");
                    core.handles().trackCurve().trackTextSetTextLayer().invoke(track, textLayer);
                    core.handles().trackCurve().trackTextSetLayout().invoke(track, movieInfo, center);
                }
                yield track;
            }
            case SOUND -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, core.handles().animation().newTrackSoundCreate(), trackName);
                if (!forBoundCreation) {
                    core.handles().trackCurve().trackSourceSetupSoundHandler().invoke(track);
                    core.handles()
                            .trackCurve()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case OTHER -> throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        };
    }

    static Object initializeSimpleTrack(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite constructorCallSite,
            final String trackName) {
        final Object track = constructorCallSite.construct();
        final Object trackGuid = core.handles().animation().newTrackGuidCreate().construct();
        core.handles().trackCurve().trackSourceSetGuid().invoke(track, trackGuid);
        core.handles().trackCurve().trackSourceSetName().invoke(track, trackName);
        core.handles().trackCurve().trackSourceSetup().invoke(track, sceneSource);
        return track;
    }

    static Object findDirectChildByGuid(
            final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackCurve().trackGroupChildren().invoke(groupTrack),
                "Editor animation group track children")) {
            final String childGuid = core.guidValue(
                    core.handles().trackCurve().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
        }
        return null;
    }

    static Object findTrackByGuid(final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackCurve().trackGroupChildren().invoke(groupTrack),
                "Editor animation group track children")) {
            final String childGuid = core.guidValue(
                    core.handles().trackCurve().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
            if (core.handles().trackCurve().trackGroupClass().isInstance(child)) {
                final Object nested = findTrackByGuid(core, child, guid);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    static void reorderChildInGroup(
            final EditorTimelineAccessCore core,
            final Object sceneDocument,
            final Object groupTrack,
            final String childTrackGuid,
            final int targetIndex,
            final String label) {
        final List<?> children = core.list(
                core.handles().trackCurve().trackGroupChildren().invoke(groupTrack),
                "Editor animation group track children");
        Object target = null;
        int currentIndex = -1;
        for (int i = 0; i < children.size(); i++) {
            final Object child = children.get(i);
            final String childGuid = core.guidValue(
                    core.handles().trackCurve().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (childTrackGuid.equals(childGuid)) {
                target = child;
                currentIndex = i;
                break;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("Animation track not found: " + childTrackGuid);
        }
        if (targetIndex >= children.size()) {
            throw new IllegalArgumentException("targetIndex out of bounds: " + targetIndex);
        }
        if (currentIndex == targetIndex) {
            return;
        }
        final Object movedTrack = target;
        core.write(
                sceneDocument,
                groupTrack,
                label,
                () -> {
                    core.handles().trackCurve().trackGroupRemoveChild().invoke(groupTrack, movedTrack, Boolean.TRUE);
                    core.handles()
                            .trackCurve()
                            .trackGroupAddChild()
                            .invoke(groupTrack, movedTrack, targetIndex, Boolean.TRUE);
                },
                () -> {
                    final List<?> updated = core.list(
                            core.handles().trackCurve().trackGroupChildren().invoke(groupTrack),
                            "Editor animation group track children");
                    return targetIndex < updated.size() && updated.get(targetIndex) == movedTrack;
                });
    }

    static Object addBoundTrackToScene(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final Object rootTrack,
            final AnimationTrackKind kind,
            final String trackName,
            final AnimationTrackAssetBinding binding,
            final File resolvedFile) {
        requireBindableSceneReference(core, fileContent, sceneSource, kind, binding);
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object created = createTrack(core, sceneSource, kind, trackName, true);
        final int insertIndex = core.list(
                        core.handles().trackCurve().trackGroupChildren().invoke(rootTrack),
                        "Editor animation root track children")
                .size();
        core.write(
                sceneDocument,
                rootTrack,
                "Turboism: Add Bound Animation Track",
                () -> {
                    applyTrackAssetBinding(core, sceneSource, created, kind, binding, resolvedFile, true);
                    core.handles()
                            .trackCurve()
                            .trackGroupAddChild()
                            .invoke(rootTrack, created, insertIndex, Boolean.TRUE);
                },
                () -> containsTrack(core, rootTrack, created) && verifyTrackAssetBinding(core, created, kind, binding));
        return created;
    }

    static void removeTrackFromScene(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final Object rootTrack,
            final String trackGuid) {
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object target = findTrackByGuid(core, rootTrack, trackGuid);
        if (target == null) {
            throw new IllegalArgumentException("Animation track not found: " + trackGuid);
        }
        final Object parent = core.handles().trackCurve().trackSourceParent().invoke(target);
        final Object ownerGroup = parent != null ? parent : rootTrack;
        core.requireInstance(
                "cubism.editor-model.track-group.class", ownerGroup, "Editor animation parent track is invalid.");
        core.write(
                sceneDocument,
                ownerGroup,
                "Turboism: Remove Track",
                () -> core.handles().trackCurve().trackGroupRemoveChild().invoke(ownerGroup, target, Boolean.TRUE),
                () -> !containsTrack(core, ownerGroup, target));
    }

    static List<Object> newNativeList(final EditorTimelineAccessCore core, final String label) {
        return EditorAnimationTimelineAccess.rawMutableList(
                core, core.handles().animation().newCarrayListCreate().construct(), label);
    }
}
