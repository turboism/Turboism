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
        final String ownerSceneGuid =
                core.guidValue(core.handles().sceneSourceGuid().invoke(sceneSource), "Editor animation scene guid");
        if (targetSceneGuid.equals(ownerSceneGuid)) {
            throw new IllegalArgumentException(
                    "A nested scene track cannot reference its own scene: " + targetSceneGuid);
        }
        for (Object sceneDocument : core.list(
                core.handles().animationFileContentSceneDocs().invoke(fileContent),
                "Editor animation scene documents")) {
            if (!core.handles().sceneDocumentClass().isInstance(sceneDocument)) {
                continue;
            }
            final Object candidate = core.handles().sceneDocumentSceneSource().invoke(sceneDocument);
            if (candidate == null) {
                continue;
            }
            final String candidateGuid =
                    core.guidValue(core.handles().sceneSourceGuid().invoke(candidate), "Editor animation scene guid");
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
                final Object resource =
                        core.handles().construct("cubism.editor-model.resource-linked-sound.create", resolvedFile);
                final Object movieInfo = sceneMovieInfo(core, sceneSource);
                if (isInitialBinding || core.handles().trackSourceSoundEffect().invoke(trackSource) == null) {
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackSoundSetMovie().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackSoundReplaceResource().invoke(trackSource, resource);
                    final Object rawDuration =
                            core.handles().trackSoundResourceDuration().invoke(trackSource, movieInfo);
                    if (rawDuration instanceof Integer duration && duration > 0) {
                        core.handles().trackSourceSetDuration().invoke(trackSource, duration);
                    }
                }
            }
            case IMAGE -> {
                final Object resource =
                        core.handles().construct("cubism.editor-model.resource-linked-image.create", resolvedFile);
                if (isInitialBinding || core.handles().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackImageSetImage().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackImageReplaceResource().invoke(trackSource, resource);
                }
            }
            case GUIDE_IMAGE -> {
                final Object resource = core.handles()
                        .construct("cubism.editor-model.resource-linked-guide-images.create", resolvedFile);
                if (isInitialBinding || core.handles().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackGuideImageSetGuideImages().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackGuideImageReplaceResource().invoke(trackSource, resource);
                }
                ensureGuideImageEffect(core, trackSource);
            }
            case LIVE2D_MODEL -> {
                final Object resource =
                        core.handles().construct("cubism.editor-model.resource-linked-model.create", resolvedFile);
                core.handles().trackModelSetModel().invoke(trackSource, resource);
            }
            case MOC3 -> {
                final Object resource =
                        core.handles().construct("cubism.editor-model.resource-linked-moc3.create", resolvedFile);
                core.handles().trackMoc3SetMoc3().invoke(trackSource, resource);
            }
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final String text = textAsset.text();
                final Object existingLayer = core.handles().trackTextTextLayer().invoke(trackSource);
                final boolean hasVisual =
                        core.handles().trackSourceVisualEffect().invoke(trackSource) != null;
                if (isInitialBinding || existingLayer == null || !hasVisual) {
                    final Object layer = core.handles().textLayerCreateSample().invokeStatic(text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(core, layer, textAsset.style().get());
                    }
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackTextSetTextLayer().invoke(trackSource, layer);
                    core.handles().trackTextSetLayout().invoke(trackSource, movieInfo, center);
                } else {
                    core.handles().textLayerSetText().invoke(existingLayer, text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(
                                core, existingLayer, textAsset.style().get());
                    } else {
                        core.handles().textLayerSetDirty().invoke(existingLayer);
                    }
                    core.handles().trackSourceSetDirty().invoke(trackSource);
                }
            }
            case SCENE -> {
                final AnimationTrackAssetBinding.SceneReference sceneReference =
                        (AnimationTrackAssetBinding.SceneReference) binding;
                final String targetSceneGuid = sceneReference.sceneGuid();
                final Object sceneGuid =
                        core.handles().construct("cubism.editor-model.scene-guid.from-string", targetSceneGuid);
                core.handles().trackSceneReplaceScene().invoke(trackSource, sceneGuid, sceneReference.resetEffects());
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
                final Object textLayer = core.handles().trackTextTextLayer().invoke(trackSource);
                final Object visualEffect =
                        core.handles().trackSourceVisualEffect().invoke(trackSource);
                yield core.handles().trackTextClass().isInstance(trackSource)
                        && visualEffect != null
                        && textLayer != null
                        && textAsset
                                .text()
                                .equals(core.handles().textLayerText().invoke(textLayer))
                        && (textAsset.style().isEmpty()
                                || matchesTextStyle(
                                        core, textLayer, textAsset.style().get()));
            }
            case SCENE -> {
                final String expectedSceneGuid = ((AnimationTrackAssetBinding.SceneReference) binding).sceneGuid();
                final Object rawGuid =
                        core.handles().trackSceneResourceSceneGuid().invoke(trackSource);
                yield rawGuid != null
                        && expectedSceneGuid.equals(core.guidValue(rawGuid, "Editor animation track scene guid"));
            }
            case LIVE2D_MODEL ->
                core.handles().trackModelClass().isInstance(trackSource)
                        && core.handles().trackModelModel().invoke(trackSource) != null;
            case MOC3 ->
                core.handles().trackMoc3Class().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null;
            case SOUND ->
                core.handles().trackSoundClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceSoundEffect().invoke(trackSource) != null;
            case IMAGE ->
                core.handles().trackImageClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceVisualEffect().invoke(trackSource) != null;
            case GUIDE_IMAGE ->
                core.handles().trackGuideImageClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackGuideImageGuideImageEffect().invoke(trackSource) != null;
            case GROUP, OTHER -> false;
        };
    }

    static boolean verifyTrackDefaultInvariants(
            final EditorTimelineAccessCore core, final Object trackSource, final AnimationTrackKind kind) {
        return switch (kind) {
            case IMAGE ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation image track duration")
                                > 0;
            case SOUND ->
                core.handles().trackSourceSoundEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation sound track duration")
                                > 0;
            case TEXT ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackTextTextLayer().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation text track duration")
                                > 0;
            case GUIDE_IMAGE ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackGuideImageGuideImageEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation guide image track duration")
                                > 0;
            case GROUP, LIVE2D_MODEL, MOC3, SCENE -> true;
            case OTHER -> false;
        };
    }

    static void applyTextStyleToLayer(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle style) {
        core.handles().textLayerSetFontSize().invoke(textLayer, style.fontSize());
        final Font font = new Font(style.fontName(), style.fontStyle(), Math.max(1, Math.round(style.fontSize())));
        core.handles().textLayerSetFont().invoke(textLayer, font);
        core.handles().textLayerSetFillColor().invoke(textLayer, createLdColor(core, style.fillColor()));
        core.handles().textLayerSetDrawColor().invoke(textLayer, createLdColor(core, style.strokeColor()));
        core.handles().textLayerSetStrokeWidth().invoke(textLayer, style.strokeWidth());
        core.handles().textLayerSetLineFeed().invoke(textLayer, style.lineFeed());
        core.handles().textLayerSetVerticalLine().invoke(textLayer, style.verticalLine());
        core.handles()
                .textLayerSetTextAlign()
                .invoke(textLayer, style.textAlign().hostCode());
        core.handles().textLayerSetCap().invoke(textLayer, style.cap());
        core.handles().textLayerSetJoin().invoke(textLayer, style.join());
        core.handles().textLayerSetMiterLimit().invoke(textLayer, style.miterLimit());
        core.handles().textLayerSetDirty().invoke(textLayer);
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
                .construct(
                        "cubism.editor-model.ld-color.create-rgba",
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
        final Object info = core.handles().sceneSourceMovieInfo().invoke(sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    static Object sceneCenter(final EditorTimelineAccessCore core, final Object movieInfo) {
        final Object center = core.handles().movieInfoCenter().invoke(movieInfo);
        core.requireInstance("cubism.editor-model.vector2.class", center, "Editor animation scene center is invalid.");
        return center;
    }

    static int defaultTrackDurationFrames(final EditorTimelineAccessCore core, final Object movieInfo) {
        final double fps =
                core.doubleValue(core.handles().movieInfoFps().invoke(movieInfo), "Editor animation scene fps");
        return Math.max(1, (int) Math.round(fps));
    }

    static void setupDefaultVisualHandler(
            final EditorTimelineAccessCore core, final Object trackSource, final Object sceneSource) {
        final Object movieInfo = sceneMovieInfo(core, sceneSource);
        final Object center = sceneCenter(core, movieInfo);
        final Object zero = core.handles().construct("cubism.editor-model.vector2.create", 0.0f, 0.0f);
        final Object one = core.handles().construct("cubism.editor-model.vector2.create", 1.0f, 1.0f);
        core.handles().trackSourceSetupVisualHandler().invoke(trackSource, center, zero, one);
    }

    static void ensureGuideImageEffect(final EditorTimelineAccessCore core, final Object trackSource) {
        final Object existing = core.handles().trackGuideImageGuideImageEffect().invoke(trackSource);
        if (existing != null) {
            return;
        }
        final Object effect =
                core.handles().construct("cubism.editor-model.effect-guide-image-default.create", trackSource);
        core.handles().trackGuideImageSetGuideImageEffect().invoke(trackSource, effect);
        final Object effectManager = core.handles().trackSourceEffectManager().invoke(trackSource);
        if (effectManager != null) {
            core.handles().effectManagerAddEffect().invoke(effectManager, effect);
        }
    }

    static boolean containsTrack(
            final EditorTimelineAccessCore core, final Object groupTrack, final Object targetTrack) {
        final String targetGuid =
                core.guidValue(core.handles().trackSourceGuid().invoke(targetTrack), "Editor animation track guid");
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
                final Object trackGuid = core.handles().construct("cubism.editor-model.track-guid.create");
                yield core.handles()
                        .construct("cubism.editor-model.track-group.create", sceneSource, trackName, trackGuid);
            }
            case LIVE2D_MODEL ->
                core.handles().construct("cubism.editor-model.track-model.create", sceneSource, trackName);
            case MOC3 -> core.handles().construct("cubism.editor-model.track-moc3.create", sceneSource, trackName);
            case SCENE -> initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-scene.create", trackName);
            case IMAGE -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    core.handles()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case GUIDE_IMAGE -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, "cubism.editor-model.track-guide-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    final Object emptyResource =
                            core.handles().construct("cubism.editor-model.resource-linked-guide-images.create-empty");
                    core.handles().trackGuideImageReplaceResource().invoke(track, emptyResource);
                    ensureGuideImageEffect(core, track);
                    core.handles()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case TEXT -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-text.create", trackName);
                if (!forBoundCreation) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    final Object textLayer =
                            core.handles().textLayerCreateSample().invokeStatic("");
                    core.handles().trackTextSetTextLayer().invoke(track, textLayer);
                    core.handles().trackTextSetLayout().invoke(track, movieInfo, center);
                }
                yield track;
            }
            case SOUND -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-sound.create", trackName);
                if (!forBoundCreation) {
                    core.handles().trackSourceSetupSoundHandler().invoke(track);
                    core.handles()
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
            final String constructorAlias,
            final String trackName) {
        final Object track = core.handles().construct(constructorAlias);
        final Object trackGuid = core.handles().construct("cubism.editor-model.track-guid.create");
        core.handles().trackSourceSetGuid().invoke(track, trackGuid);
        core.handles().trackSourceSetName().invoke(track, trackName);
        core.handles().trackSourceSetup().invoke(track, sceneSource);
        return track;
    }

    static Object findDirectChildByGuid(
            final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children")) {
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
        }
        return null;
    }

    static Object findTrackByGuid(final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children")) {
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
            if (core.handles().trackGroupClass().isInstance(child)) {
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
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children");
        Object target = null;
        int currentIndex = -1;
        for (int i = 0; i < children.size(); i++) {
            final Object child = children.get(i);
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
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
                    core.handles().trackGroupRemoveChild().invoke(groupTrack, movedTrack, Boolean.TRUE);
                    core.handles().trackGroupAddChild().invoke(groupTrack, movedTrack, targetIndex, Boolean.TRUE);
                },
                () -> {
                    final List<?> updated = core.list(
                            core.handles().trackGroupChildren().invoke(groupTrack),
                            "Editor animation group track children");
                    return targetIndex < updated.size() && updated.get(targetIndex) == movedTrack;
                });
    }

    static List<Object> newNativeList(final EditorTimelineAccessCore core, final String label) {
        return EditorAnimationTimelineAccess.rawMutableList(
                core, core.handles().construct("cubism.editor-model.carray-list.create"), label);
    }
}
