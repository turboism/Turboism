package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.EditorTrackAssetGrantBridge;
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
                core.resolver.invoke("cubism.editor-model.scene-source.guid", sceneSource),
                "Editor animation scene guid");
        if (targetSceneGuid.equals(ownerSceneGuid)) {
            throw new IllegalArgumentException(
                    "A nested scene track cannot reference its own scene: " + targetSceneGuid);
        }
        for (Object sceneDocument : core.list(
                core.resolver.invoke("cubism.editor-model.animation-file-content.scene-docs", fileContent),
                "Editor animation scene documents")) {
            if (!core.resolver.isInstance("cubism.editor-model.scene-document.class", sceneDocument)) {
                continue;
            }
            final Object candidate =
                    core.resolver.invoke("cubism.editor-model.scene-document.scene-source", sceneDocument);
            if (candidate == null) {
                continue;
            }
            final String candidateGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.scene-source.guid", candidate),
                    "Editor animation scene guid");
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
                        core.resolver.construct("cubism.editor-model.resource-linked-sound.create", resolvedFile);
                final Object movieInfo = sceneMovieInfo(core, sceneSource);
                if (isInitialBinding
                        || core.resolver.invoke("cubism.editor-model.track-source.sound-effect", trackSource) == null) {
                    final Object center = sceneCenter(core, movieInfo);
                    core.resolver.invoke(
                            "cubism.editor-model.track-sound.set-movie", trackSource, resource, movieInfo, center);
                } else {
                    core.resolver.invoke("cubism.editor-model.track-sound.replace-resource", trackSource, resource);
                    final Object rawDuration = core.resolver.invoke(
                            "cubism.editor-model.track-sound.resource-duration", trackSource, movieInfo);
                    if (rawDuration instanceof Integer duration && duration > 0) {
                        core.resolver.invoke("cubism.editor-model.track-source.set-duration", trackSource, duration);
                    }
                }
            }
            case IMAGE -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-image.create", resolvedFile);
                if (isInitialBinding
                        || core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource)
                                == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.resolver.invoke(
                            "cubism.editor-model.track-image.set-image", trackSource, resource, movieInfo, center);
                } else {
                    core.resolver.invoke("cubism.editor-model.track-image.replace-resource", trackSource, resource);
                }
            }
            case GUIDE_IMAGE -> {
                final Object resource = core.resolver.construct(
                        "cubism.editor-model.resource-linked-guide-images.create", resolvedFile);
                if (isInitialBinding
                        || core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource)
                                == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.resolver.invoke(
                            "cubism.editor-model.track-guide-image.set-guide-images",
                            trackSource,
                            resource,
                            movieInfo,
                            center);
                } else {
                    core.resolver.invoke(
                            "cubism.editor-model.track-guide-image.replace-resource", trackSource, resource);
                }
                ensureGuideImageEffect(core, trackSource);
            }
            case LIVE2D_MODEL -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-model.create", resolvedFile);
                core.resolver.invoke("cubism.editor-model.track-model.set-model", trackSource, resource);
            }
            case MOC3 -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-moc3.create", resolvedFile);
                core.resolver.invoke("cubism.editor-model.track-moc3.set-moc3", trackSource, resource);
            }
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final String text = textAsset.text();
                final Object existingLayer =
                        core.resolver.invoke("cubism.editor-model.track-text.text-layer", trackSource);
                final boolean hasVisual =
                        core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null;
                if (isInitialBinding || existingLayer == null || !hasVisual) {
                    final Object layer =
                            core.resolver.invokeStatic("cubism.editor-model.text-layer.create-sample", text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(core, layer, textAsset.style().get());
                    }
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.resolver.invoke("cubism.editor-model.track-text.set-text-layer", trackSource, layer);
                    core.resolver.invoke("cubism.editor-model.track-text.set-layout", trackSource, movieInfo, center);
                } else {
                    core.resolver.invoke("cubism.editor-model.text-layer.set-text", existingLayer, text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(
                                core, existingLayer, textAsset.style().get());
                    } else {
                        core.resolver.invoke("cubism.editor-model.text-layer.set-dirty", existingLayer);
                    }
                    core.resolver.invoke("cubism.editor-model.track-source.set-dirty", trackSource);
                }
            }
            case SCENE -> {
                final AnimationTrackAssetBinding.SceneReference sceneReference =
                        (AnimationTrackAssetBinding.SceneReference) binding;
                final String targetSceneGuid = sceneReference.sceneGuid();
                final Object sceneGuid =
                        core.resolver.construct("cubism.editor-model.scene-guid.from-string", targetSceneGuid);
                core.resolver.invoke(
                        "cubism.editor-model.track-scene.replace-scene",
                        trackSource,
                        sceneGuid,
                        sceneReference.resetEffects());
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
                final Object textLayer = core.resolver.invoke("cubism.editor-model.track-text.text-layer", trackSource);
                final Object visualEffect =
                        core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource);
                yield core.resolver.isInstance("cubism.editor-model.track-text.class", trackSource)
                        && visualEffect != null
                        && textLayer != null
                        && textAsset
                                .text()
                                .equals(core.resolver.invoke("cubism.editor-model.text-layer.text", textLayer))
                        && (textAsset.style().isEmpty()
                                || matchesTextStyle(
                                        core, textLayer, textAsset.style().get()));
            }
            case SCENE -> {
                final String expectedSceneGuid = ((AnimationTrackAssetBinding.SceneReference) binding).sceneGuid();
                final Object rawGuid =
                        core.resolver.invoke("cubism.editor-model.track-scene.resource-scene-guid", trackSource);
                yield rawGuid != null
                        && expectedSceneGuid.equals(core.guidValue(rawGuid, "Editor animation track scene guid"));
            }
            case LIVE2D_MODEL ->
                core.resolver.isInstance("cubism.editor-model.track-model.class", trackSource)
                        && core.resolver.invoke("cubism.editor-model.track-model.model", trackSource) != null;
            case MOC3 ->
                core.resolver.isInstance("cubism.editor-model.track-moc3.class", trackSource)
                        && core.resolver.invoke("cubism.editor-model.track-source.guid", trackSource) != null;
            case SOUND ->
                core.resolver.isInstance("cubism.editor-model.track-sound.class", trackSource)
                        && core.resolver.invoke("cubism.editor-model.track-source.guid", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-source.sound-effect", trackSource) != null;
            case IMAGE ->
                core.resolver.isInstance("cubism.editor-model.track-image.class", trackSource)
                        && core.resolver.invoke("cubism.editor-model.track-source.guid", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null;
            case GUIDE_IMAGE ->
                core.resolver.isInstance("cubism.editor-model.track-guide-image.class", trackSource)
                        && core.resolver.invoke("cubism.editor-model.track-source.guid", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-guide-image.guide-image-effect", trackSource)
                                != null;
            case GROUP, OTHER -> false;
        };
    }

    static boolean verifyTrackDefaultInvariants(
            final EditorTimelineAccessCore core, final Object trackSource, final AnimationTrackKind kind) {
        return switch (kind) {
            case IMAGE ->
                core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null
                        && core.intValue(
                                        core.resolver.invoke("cubism.editor-model.track-source.duration", trackSource),
                                        "Editor animation image track duration")
                                > 0;
            case SOUND ->
                core.resolver.invoke("cubism.editor-model.track-source.sound-effect", trackSource) != null
                        && core.intValue(
                                        core.resolver.invoke("cubism.editor-model.track-source.duration", trackSource),
                                        "Editor animation sound track duration")
                                > 0;
            case TEXT ->
                core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-text.text-layer", trackSource) != null
                        && core.intValue(
                                        core.resolver.invoke("cubism.editor-model.track-source.duration", trackSource),
                                        "Editor animation text track duration")
                                > 0;
            case GUIDE_IMAGE ->
                core.resolver.invoke("cubism.editor-model.track-source.visual-effect", trackSource) != null
                        && core.resolver.invoke("cubism.editor-model.track-guide-image.guide-image-effect", trackSource)
                                != null
                        && core.intValue(
                                        core.resolver.invoke("cubism.editor-model.track-source.duration", trackSource),
                                        "Editor animation guide image track duration")
                                > 0;
            case GROUP, LIVE2D_MODEL, MOC3, SCENE -> true;
            case OTHER -> false;
        };
    }

    static void applyTextStyleToLayer(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle style) {
        core.resolver.invoke("cubism.editor-model.text-layer.set-font-size", textLayer, style.fontSize());
        final Font font = new Font(style.fontName(), style.fontStyle(), Math.max(1, Math.round(style.fontSize())));
        core.resolver.invoke("cubism.editor-model.text-layer.set-font", textLayer, font);
        core.resolver.invoke(
                "cubism.editor-model.text-layer.set-fill-color", textLayer, createLdColor(core, style.fillColor()));
        core.resolver.invoke(
                "cubism.editor-model.text-layer.set-draw-color", textLayer, createLdColor(core, style.strokeColor()));
        core.resolver.invoke("cubism.editor-model.text-layer.set-stroke-width", textLayer, style.strokeWidth());
        core.resolver.invoke("cubism.editor-model.text-layer.set-line-feed", textLayer, style.lineFeed());
        core.resolver.invoke("cubism.editor-model.text-layer.set-vertical-line", textLayer, style.verticalLine());
        core.resolver.invoke(
                "cubism.editor-model.text-layer.set-text-align",
                textLayer,
                style.textAlign().hostCode());
        core.resolver.invoke("cubism.editor-model.text-layer.set-cap", textLayer, style.cap());
        core.resolver.invoke("cubism.editor-model.text-layer.set-join", textLayer, style.join());
        core.resolver.invoke("cubism.editor-model.text-layer.set-miter-limit", textLayer, style.miterLimit());
        core.resolver.invoke("cubism.editor-model.text-layer.set-dirty", textLayer);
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
        return core.resolver.construct(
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
        final Object info = core.resolver.invoke("cubism.editor-model.scene-source.movie-info", sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    static Object sceneCenter(final EditorTimelineAccessCore core, final Object movieInfo) {
        final Object center = core.resolver.invoke("cubism.editor-model.movie-info.center", movieInfo);
        core.requireInstance("cubism.editor-model.vector2.class", center, "Editor animation scene center is invalid.");
        return center;
    }

    static int defaultTrackDurationFrames(final EditorTimelineAccessCore core, final Object movieInfo) {
        final double fps = core.doubleValue(
                core.resolver.invoke("cubism.editor-model.movie-info.fps", movieInfo), "Editor animation scene fps");
        return Math.max(1, (int) Math.round(fps));
    }

    static void setupDefaultVisualHandler(
            final EditorTimelineAccessCore core, final Object trackSource, final Object sceneSource) {
        final Object movieInfo = sceneMovieInfo(core, sceneSource);
        final Object center = sceneCenter(core, movieInfo);
        final Object zero = core.resolver.construct("cubism.editor-model.vector2.create", 0.0f, 0.0f);
        final Object one = core.resolver.construct("cubism.editor-model.vector2.create", 1.0f, 1.0f);
        core.resolver.invoke("cubism.editor-model.track-source.setup-visual-handler", trackSource, center, zero, one);
    }

    static void ensureGuideImageEffect(final EditorTimelineAccessCore core, final Object trackSource) {
        final Object existing =
                core.resolver.invoke("cubism.editor-model.track-guide-image.guide-image-effect", trackSource);
        if (existing != null) {
            return;
        }
        final Object effect =
                core.resolver.construct("cubism.editor-model.effect-guide-image-default.create", trackSource);
        core.resolver.invoke("cubism.editor-model.track-guide-image.set-guide-image-effect", trackSource, effect);
        final Object effectManager =
                core.resolver.invoke("cubism.editor-model.track-source.effect-manager", trackSource);
        if (effectManager != null) {
            core.resolver.invoke("cubism.editor-model.effect-manager.add-effect", effectManager, effect);
        }
    }

    static boolean containsTrack(
            final EditorTimelineAccessCore core, final Object groupTrack, final Object targetTrack) {
        final String targetGuid = core.guidValue(
                core.resolver.invoke("cubism.editor-model.track-source.guid", targetTrack),
                "Editor animation track guid");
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
                final Object trackGuid = core.resolver.construct("cubism.editor-model.track-guid.create");
                yield core.resolver.construct(
                        "cubism.editor-model.track-group.create", sceneSource, trackName, trackGuid);
            }
            case LIVE2D_MODEL ->
                core.resolver.construct("cubism.editor-model.track-model.create", sceneSource, trackName);
            case MOC3 -> core.resolver.construct("cubism.editor-model.track-moc3.create", sceneSource, trackName);
            case SCENE -> initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-scene.create", trackName);
            case IMAGE -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    core.resolver.invoke(
                            "cubism.editor-model.track-source.set-duration",
                            track,
                            defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case GUIDE_IMAGE -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, "cubism.editor-model.track-guide-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    final Object emptyResource =
                            core.resolver.construct("cubism.editor-model.resource-linked-guide-images.create-empty");
                    core.resolver.invoke(
                            "cubism.editor-model.track-guide-image.replace-resource", track, emptyResource);
                    ensureGuideImageEffect(core, track);
                    core.resolver.invoke(
                            "cubism.editor-model.track-source.set-duration",
                            track,
                            defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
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
                            core.resolver.invokeStatic("cubism.editor-model.text-layer.create-sample", "");
                    core.resolver.invoke("cubism.editor-model.track-text.set-text-layer", track, textLayer);
                    core.resolver.invoke("cubism.editor-model.track-text.set-layout", track, movieInfo, center);
                }
                yield track;
            }
            case SOUND -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-sound.create", trackName);
                if (!forBoundCreation) {
                    core.resolver.invoke("cubism.editor-model.track-source.setup-sound-handler", track);
                    core.resolver.invoke(
                            "cubism.editor-model.track-source.set-duration",
                            track,
                            defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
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
        final Object track = core.resolver.construct(constructorAlias);
        final Object trackGuid = core.resolver.construct("cubism.editor-model.track-guid.create");
        core.resolver.invoke("cubism.editor-model.track-source.set-guid", track, trackGuid);
        core.resolver.invoke("cubism.editor-model.track-source.set-name", track, trackName);
        core.resolver.invoke("cubism.editor-model.track-source.setup", track, sceneSource);
        return track;
    }

    static Object findDirectChildByGuid(
            final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.resolver.invoke("cubism.editor-model.track-group.children", groupTrack),
                "Editor animation group track children")) {
            final String childGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.track-source.guid", child),
                    "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
        }
        return null;
    }

    static Object findTrackByGuid(final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.resolver.invoke("cubism.editor-model.track-group.children", groupTrack),
                "Editor animation group track children")) {
            final String childGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.track-source.guid", child),
                    "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
            if (core.resolver.isInstance("cubism.editor-model.track-group.class", child)) {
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
                core.resolver.invoke("cubism.editor-model.track-group.children", groupTrack),
                "Editor animation group track children");
        Object target = null;
        int currentIndex = -1;
        for (int i = 0; i < children.size(); i++) {
            final Object child = children.get(i);
            final String childGuid = core.guidValue(
                    core.resolver.invoke("cubism.editor-model.track-source.guid", child),
                    "Editor animation track guid");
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
                    core.resolver.invoke(
                            "cubism.editor-model.track-group.remove-child", groupTrack, movedTrack, Boolean.TRUE);
                    core.resolver.invoke(
                            "cubism.editor-model.track-group.add-child",
                            groupTrack,
                            movedTrack,
                            targetIndex,
                            Boolean.TRUE);
                },
                () -> {
                    final List<?> updated = core.list(
                            core.resolver.invoke("cubism.editor-model.track-group.children", groupTrack),
                            "Editor animation group track children");
                    return targetIndex < updated.size() && updated.get(targetIndex) == movedTrack;
                });
    }

    static List<Object> newNativeList(final EditorTimelineAccessCore core, final String label) {
        return EditorAnimationTimelineAccess.rawMutableList(
                core, core.resolver.construct("cubism.editor-model.carray-list.create"), label);
    }
}
