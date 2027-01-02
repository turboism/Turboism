package dev.turboism.adapter.cubism.command.lipsync;

import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Package-private scene construction, visual transform copying, and lip-sync baking helpers for
 * {@link VerifiedCreateSceneFromSoundsExecutor}.
 */
final class CreateSceneFromSoundsSceneBuilder {

    private CreateSceneFromSoundsSceneBuilder() {}

    static boolean hasLipSyncParameters(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object lipSyncEnum, final Object modelTrack) {
        final Object model = sites.trackLive2DModelModel().invoke(modelTrack);
        if (model == null) {
            return false;
        }
        final Object modelInfo = sites.modelModelInfo().invoke(model);
        if (modelInfo == null) {
            return false;
        }
        final Object effectParamGroups = sites.modelInfoEffectParameterGroups().invoke(modelInfo);
        if (effectParamGroups == null) {
            return false;
        }
        final Object rawLipSyncParams = sites.effectParameterGroupsGet().invoke(effectParamGroups, lipSyncEnum);
        return rawLipSyncParams instanceof List<?> lipSyncParams && !lipSyncParams.isEmpty();
    }

    record BuiltSceneResult(Object sceneSource, int keyframesWritten) {}

    static BuiltSceneResult buildSceneForSound(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object animation,
            final Object modelCompanion,
            final Object lipSyncEnum,
            final File modelSrcFile,
            final Object sourceModelTrack,
            final File soundFile,
            final Object soundResource,
            final OfflineWavLipSyncSampler.PreSampledAudio preSampled,
            final int sceneWidth,
            final int sceneHeight) {
        final Object rawSoundSrcFile = sites.resourceGetSrcFile().invoke(soundResource);
        final File effectiveSoundFile = rawSoundSrcFile instanceof File f ? f : soundFile;
        final String sceneName = stripExtension(effectiveSoundFile.getName());

        final Object sceneSource = sites.sceneSourceCreate().construct(animation, sceneName);
        if (sceneSource == null) {
            throw new IllegalStateException("CSceneSource constructor returned null");
        }
        final Object rootTrack = sites.sceneSourceRootTrack().invoke(sceneSource);
        final Object movieInfo = sites.sceneMovieInfo().invoke(sceneSource);
        final Object canvas = sites.sceneSourceCanvas().invoke(sceneSource);
        if (rootTrack == null || movieInfo == null || canvas == null) {
            throw new IllegalStateException("CSceneSource missing rootTrack, movieInfo, or canvas");
        }

        final Object newModelTrack = sites.trackLive2DModelCreate().invoke(modelCompanion, sceneSource, modelSrcFile);
        if (newModelTrack == null) {
            throw new IllegalStateException("CMvTrack_Live2DModel_Source factory returned null");
        }
        copyVisualTransform(sites, sourceModelTrack, newModelTrack);
        sites.trackGroupAddChild().invoke(rootTrack, newModelTrack, -1, Boolean.TRUE);

        final Object zeroVec = sites.vector2Create().construct(0.0f, 0.0f);
        if (zeroVec == null) {
            throw new IllegalStateException("GVector2 constructor returned null");
        }
        final Object soundTrack =
                sites.trackSoundCreate().construct(sceneSource, sceneName, soundResource, movieInfo, zeroVec);
        if (soundTrack == null) {
            throw new IllegalStateException("CMvTrack_JavaSoundTrack_Source constructor returned null");
        }
        sites.trackGroupAddChild().invoke(rootTrack, soundTrack, 0, Boolean.TRUE);

        final int keyframesWritten =
                bakeLipSyncIfConfigured(sites, lipSyncEnum, newModelTrack, soundTrack, movieInfo, preSampled);

        final Object rawDuration = sites.mediaTrackDuration().invoke(soundTrack);
        if (!(rawDuration instanceof Number durationNum)) {
            throw new IllegalStateException("Sound track duration is not a Number: " + rawDuration);
        }
        final int duration = durationNum.intValue();
        sites.trackSetDuration().invoke(newModelTrack, duration);
        sites.movieInfoSetDuration().invoke(movieInfo, duration);
        sites.movieInfoSetWorkspaceEnd().invoke(movieInfo, duration);
        sites.imageCanvasSetPixelWidth().invoke(canvas, sceneWidth);
        sites.imageCanvasSetPixelHeight().invoke(canvas, sceneHeight);
        return new BuiltSceneResult(sceneSource, keyframesWritten);
    }

    private static void copyVisualTransform(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object sourceModelTrack,
            final Object targetModelTrack) {
        final Object targetVisual = sites.trackVisualEffect().invoke(targetModelTrack);
        final Object sourceVisual = sites.trackVisualEffect().invoke(sourceModelTrack);
        if (targetVisual == null || sourceVisual == null) {
            return;
        }
        final Object targetAttrXY = sites.visualEffectAttrXY().invoke(targetVisual);
        final Object sourceAttrXY = sites.visualEffectAttrXY().invoke(sourceVisual);
        if (targetAttrXY != null && sourceAttrXY != null) {
            final Object point = sites.attrPtGetPoint().invoke(sourceAttrXY, 0);
            if (point != null) {
                sites.attrPtSetValueAuto().invoke(targetAttrXY, 0, point);
            }
        }
        final Object targetAnchorXY = sites.visualEffectAttrAnchorXY().invoke(targetVisual);
        final Object sourceAnchorXY = sites.visualEffectAttrAnchorXY().invoke(sourceVisual);
        if (targetAnchorXY != null && sourceAnchorXY != null) {
            final Object point = sites.attrPtGetPoint().invoke(sourceAnchorXY, 0);
            if (point != null) {
                sites.attrPtSetValueAuto().invoke(targetAnchorXY, 0, point);
            }
        }
        copyScaleBaseValue(
                sites,
                sites.visualEffectAttrScaleX().invoke(sourceVisual),
                sites.visualEffectAttrScaleX().invoke(targetVisual));
        copyScaleBaseValue(
                sites,
                sites.visualEffectAttrScaleY().invoke(sourceVisual),
                sites.visualEffectAttrScaleY().invoke(targetVisual));
    }

    private static void copyScaleBaseValue(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object sourceScaleAttr,
            final Object targetScaleAttr) {
        if (sourceScaleAttr == null || targetScaleAttr == null) {
            return;
        }
        final Object targetSeq = sites.attrFGetValueData().invoke(targetScaleAttr);
        if (targetSeq == null) {
            return;
        }
        final Object rawScale = sites.attrFGetDoubleValue().invoke(sourceScaleAttr, 0);
        if (rawScale instanceof Number scaleNum) {
            sites.valueSequenceSetBaseValue().invoke(targetSeq, scaleNum.doubleValue());
        }
    }

    private static int bakeLipSyncIfConfigured(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object lipSyncEnum,
            final Object modelTrack,
            final Object soundTrack,
            final Object movieInfo,
            final OfflineWavLipSyncSampler.PreSampledAudio preSampled) {
        if (!hasLipSyncParameters(sites, lipSyncEnum, modelTrack)) {
            // Model has no LIPSYNC parameters configured: skip lip-sync baking without showing HintLipSyncSetting.
            return 0;
        }

        final Object lipSyncEffect = sites.trackLive2DModelLipSyncEffect().invoke(modelTrack);
        final Object lipSyncCompanion = sites.lipSyncEffectCompanion().readStatic();
        if (lipSyncEffect == null || lipSyncCompanion == null) {
            throw new IllegalStateException("LipSync effect or companion unavailable on model track");
        }
        final Object soundLevelAttrId = sites.lipSyncEffectAttrSoundLevel().invoke(lipSyncCompanion);
        if (soundLevelAttrId == null) {
            throw new IllegalStateException("LipSync ATTR_SOUND_LEVEL id is null");
        }
        final Object attr = sites.effectGetAttr().invoke(lipSyncEffect, soundLevelAttrId);
        if (attr == null || !sites.attrFClass().isInstance(attr)) {
            throw new IllegalStateException("LipSync sound level attribute is missing or not CMvAttrF");
        }
        final Object valueData = sites.attrFGetValueData().invoke(attr);
        if (valueData == null || !sites.mutableSequenceClass().isInstance(valueData)) {
            throw new IllegalStateException("LipSync sound level sequence is missing or not CMutableSequence");
        }

        final Object rawFps = sites.movieInfoFps().invoke(movieInfo);
        if (!(rawFps instanceof Number fpsNum)
                || !Double.isFinite(fpsNum.doubleValue())
                || fpsNum.doubleValue() <= 0.0) {
            throw new IllegalStateException("Invalid scene FPS for lip-sync baking: " + rawFps);
        }
        final double fps = fpsNum.doubleValue();

        final Object rawStart = sites.mediaTrackStart().invoke(soundTrack);
        final Object rawEnd = sites.trackEnd().invoke(soundTrack);
        final Object rawStartFrame = sites.mediaSoundTrackStartFrame().invoke(soundTrack);
        if (!(rawStart instanceof Number startNum)
                || !(rawEnd instanceof Number endNum)
                || !(rawStartFrame instanceof Number startFrameNum)) {
            throw new IllegalStateException("Sound track frame bounds are unavailable");
        }
        final int trackStart = startNum.intValue();
        final int trackEnd = endNum.intValue();
        final int soundStartFrame = startFrameNum.intValue();

        // The newly created CSceneSource has an empty CMutableSequence for ATTR_SOUND_LEVEL, so
        // per-frame mutableSequenceRemoveDoubleValueAuto calls are unnecessary. Write only even
        // frames (step 2) via unboxed primitive call sites to avoid boxing and varargs allocations.
        int keyframesWritten = 0;
        final VerifiedMethodCallSite setDoubleValueAuto = sites.mutableSequenceSetDoubleValueAuto();
        if (preSampled != null && preSampled.offlineSampled()) {
            for (int frame = trackStart; frame <= trackEnd; frame += 2) {
                final double level01 = preSampled.levelAt(frame, trackStart, soundStartFrame, fps);
                setDoubleValueAuto.invokeVoid(valueData, frame, Double.isFinite(level01) ? level01 : 0.0);
                keyframesWritten++;
            }
        } else {
            final Object nullProgress = sites.nullProgressMonitorCreate().construct();
            if (nullProgress == null) {
                throw new IllegalStateException("Null progress monitor constructor returned null");
            }
            final Object soundLevel = sites.soundTrackGetSoundLevel().invoke(soundTrack, nullProgress);
            if (soundLevel == null) {
                throw new IllegalStateException("Failed to compute MovieSoundLevel for sound track");
            }
            final VerifiedMethodCallSite getLevel01 = sites.movieSoundLevelGetLevel01();
            for (int frame = trackStart; frame <= trackEnd; frame += 2) {
                final double sec = (frame - soundStartFrame) / fps;
                final double rawLevel = getLevel01.invokeDouble(soundLevel, sec);
                final double level01 = Double.isFinite(rawLevel) ? rawLevel : 0.0;
                setDoubleValueAuto.invokeVoid(valueData, frame, level01);
                keyframesWritten++;
            }
        }

        final Object seqCompanion = sites.mutableSequenceCompanion().readStatic();
        if (seqCompanion != null) {
            sites.mutableSequenceOptimizeCurve().invoke(seqCompanion, valueData, null);
        }
        return keyframesWritten;
    }

    private static String stripExtension(final String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return "Scene";
        }
        final int dot = fileName.lastIndexOf('.');
        if (dot <= 0) {
            return fileName;
        }
        return fileName.substring(0, dot);
    }

    static double snapshotSceneFps(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object animation, final double defaultFps) {
        final Object currentScene = sites.animationCurrentScene().invoke(animation);
        if (currentScene == null) {
            return defaultFps;
        }
        final Object movieInfo = sites.sceneMovieInfo().invoke(currentScene);
        if (movieInfo == null) {
            return defaultFps;
        }
        final Object rawFps = sites.movieInfoFps().invoke(movieInfo);
        if (rawFps instanceof Number fpsNum && Double.isFinite(fpsNum.doubleValue()) && fpsNum.doubleValue() > 0.0) {
            return fpsNum.doubleValue();
        }
        return defaultFps;
    }

    static void addBuiltScenes(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object content, final List<Object> builtScenes) {
        final int lastIndex = builtScenes.size() - 1;
        for (int i = 0; i < builtScenes.size(); i++) {
            final boolean openScene = i == lastIndex;
            sites.animationContentAddScene().invoke(content, builtScenes.get(i), Boolean.valueOf(openScene));
        }
    }

    static void refreshAnimationScenesAndDirty(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object content) {
        final Object completePack = sites.animationContentCompletePack().invoke(content);
        if (completePack != null) {
            final Object updateManager = sites.completePackUpdateManager().invoke(completePack);
            if (updateManager != null) {
                sites.updateManagerUpdateScene().invoke(updateManager, content);
            }
        }
        sites.animationContentUpdateLastModified().invoke(content);
    }

    static void cancelOpenAnimationEdit(final GeneratedCreateSceneFromSoundsCallSites sites, final Object editMode) {
        try {
            if (Boolean.TRUE.equals(sites.sceneEditModeIsEditing().invoke(editMode))) {
                sites.sceneEditModeEndEdit().invoke(editMode, Boolean.TRUE, null);
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup before reporting FAILED.
        }
    }

    static Set<Object> snapshotSceneDocs(final GeneratedCreateSceneFromSoundsCallSites sites, final Object content) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = sites.animationContentSceneDocs().invoke(content);
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    static List<Object> collectAddedSceneDocs(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object content,
            final Set<Object> existingSceneDocs) {
        final Object rawDocs = sites.animationContentSceneDocs().invoke(content);
        if (!(rawDocs instanceof List<?> currentDocs)) {
            return List.of();
        }
        final List<Object> addedDocs = new ArrayList<>();
        for (final Object doc : currentDocs) {
            if (doc != null && !existingSceneDocs.contains(doc)) {
                addedDocs.add(doc);
            }
        }
        return addedDocs;
    }

    static void rollbackAddedSceneDocs(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object content,
            final Set<Object> existingSceneDocs) {
        try {
            final List<Object> addedDocs = collectAddedSceneDocs(sites, content, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                sites.animationContentDeleteScene().invoke(content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    static Set<Object> snapshotResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object resourceManager) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawEntries = sites.resourceManagerRefList().invoke(resourceManager);
        if (rawEntries instanceof List<?> entries) {
            snapshot.addAll(entries);
        }
        return snapshot;
    }

    static List<Object> collectAddedResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object resourceManager,
            final Set<Object> existingEntries) {
        final Object rawEntries = sites.resourceManagerRefList().invoke(resourceManager);
        if (!(rawEntries instanceof List<?> currentEntries)) {
            return List.of();
        }
        final List<Object> addedEntries = new ArrayList<>();
        for (final Object entry : currentEntries) {
            if (entry != null && !existingEntries.contains(entry)) {
                addedEntries.add(entry);
            }
        }
        return addedEntries;
    }

    static void rollbackAddedResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object resourceManager,
            final Object rootGroup,
            final Set<Object> existingEntries) {
        try {
            final List<Object> addedEntries = collectAddedResourceEntries(sites, resourceManager, existingEntries);
            for (int i = addedEntries.size() - 1; i >= 0; i--) {
                sites.resourceGroupRemove().invoke(rootGroup, addedEntries.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }
}
