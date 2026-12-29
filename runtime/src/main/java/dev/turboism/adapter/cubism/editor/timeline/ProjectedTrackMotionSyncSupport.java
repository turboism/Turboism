package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/** Track-scoped temporary MotionSync read, write, and async bake helpers for {@link ProjectedTrack}. */
final class ProjectedTrackMotionSyncSupport {

    private ProjectedTrackMotionSyncSupport() {}

    static Optional<AnimationTrackMotionSyncState> motionSyncState(final ProjectedTrack track) {
        if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
            return Optional.empty();
        }
        final EditorTimelineAccessCore core = track.core;
        core.requireTemporaryMotionSyncReadAuthorization();
        return EditorHostThread.dispatch("Read track MotionSync state", () -> {
            core.requireCurrent();
            return Optional.of(NativeMotionSyncBridge.readTrackMotionSyncState(
                    core.resolver, track.sceneSource, trackGuidObject(track)));
        });
    }

    static AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final ProjectedTrack track, final List<MotionSyncSettings.Setting> settings) {
        Objects.requireNonNull(settings, "settings");
        if (settings.isEmpty()) {
            throw new IllegalArgumentException("settings must be non-empty");
        }
        new MotionSyncSettings.DocumentSpec(settings);
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Load temporary MotionSync settings", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final AnimationTrackMotionSyncState before =
                    NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, track.sceneSource, trackGuid);
            final Set<String> existingIds = new HashSet<>();
            for (final MotionSyncSettings.Setting existing : before.referredSettings()) {
                existingIds.add(existing.id());
            }
            final Set<String> expectedUncollidedIds = new HashSet<>();
            for (final MotionSyncSettings.Setting requested : settings) {
                if (!existingIds.contains(requested.id())) {
                    expectedUncollidedIds.add(requested.id());
                }
            }
            final int expectedMinTemporaryCount = before.temporarySettings().size() + settings.size();
            final List<Object> nativeSettings = NativeMotionSyncBridge.toNativeSettings(core.resolver, settings);
            final String label = "Turboism: Load Temporary MotionSync Settings";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> core.handles()
                            .editLifecycle()
                            .tempMotionSyncMapLoadSources()
                            .invoke(temporaryMap, trackGuid, nativeSettings),
                    () -> {
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        if (!after.hasTemporarySettings()
                                || after.temporarySettings().size() < expectedMinTemporaryCount) {
                            return false;
                        }
                        final Set<String> afterTempIds = new HashSet<>();
                        for (final MotionSyncSettings.Setting temp : after.temporarySettings()) {
                            afterTempIds.add(temp.id());
                        }
                        return afterTempIds.containsAll(expectedUncollidedIds);
                    });
            return NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, track.sceneSource, trackGuid);
        });
    }

    static Optional<String> resetTemporaryMotionSyncTarget(final ProjectedTrack track, final String settingId) {
        if (settingId == null || settingId.isBlank()) {
            throw new IllegalArgumentException("settingId must be non-blank");
        }
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Reset temporary MotionSync target", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final Object nativeSource = NativeMotionSyncBridge.findTemporaryTrackSettingById(
                    core.resolver, temporaryMap, trackGuid, settingId);
            if (nativeSource == null) {
                throw new IllegalArgumentException("Unknown track MotionSync setting id: " + settingId);
            }
            final boolean wasTemporary = Boolean.TRUE.equals(core.handles()
                    .editLifecycle()
                    .tempMotionSyncMapIsTemporary()
                    .invoke(temporaryMap, trackGuid, nativeSource));
            final AtomicReference<String> updatedId = new AtomicReference<>();
            final String label = "Turboism: Reset Temporary MotionSync Target";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> {
                        final Object raw = core.handles()
                                .editLifecycle()
                                .tempMotionSyncMapResetSourceListAndUpdateTargetId()
                                .invoke(temporaryMap, trackGuid, nativeSource);
                        updatedId.set(raw instanceof String s && !s.isBlank() ? s : null);
                    },
                    () -> {
                        final String targetId = updatedId.get();
                        if (targetId == null) {
                            return false;
                        }
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        final boolean targetInReferred =
                                after.referredSettings().stream().anyMatch(s -> targetId.equals(s.id()));
                        if (!targetInReferred) {
                            return false;
                        }
                        if (!targetId.equals(settingId)) {
                            final boolean targetIsTemporary =
                                    after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                            final boolean originalStillReferred =
                                    after.referredSettings().stream().anyMatch(s -> settingId.equals(s.id()));
                            return targetIsTemporary && originalStillReferred;
                        }
                        return !wasTemporary
                                || after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                    });
            return Optional.ofNullable(updatedId.get());
        });
    }

    static void clearTemporaryMotionSyncSettings(final ProjectedTrack track) {
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        EditorHostThread.dispatch("Clear temporary MotionSync settings", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final String label = "Turboism: Clear Temporary MotionSync Settings";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> core.handles()
                            .editLifecycle()
                            .tempMotionSyncMapRemoveAllTemporarySources()
                            .invoke(temporaryMap, trackGuid),
                    () -> {
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        return !after.hasTemporarySettings() && !after.accessibleSettingTemporary();
                    });
            return null;
        });
    }

    static CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final ProjectedTrack track, final MotionSyncSettings.TrackBakeRequest request) {
        Objects.requireNonNull(request, "request");
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        core.requireTrackMotionSyncBakeAuthorization(request.commitToTrack());
        final Object trackGuid = EditorHostThread.dispatch("Bake MotionSync curves", () -> {
            core.requireCurrent();
            return trackGuidObject(track);
        });
        return NativeMotionSyncBridge.bakeTrackAsync(
                core.resolver,
                core.modelGuard(),
                core.identity(),
                core.model(),
                track.sceneSource,
                trackGuid,
                track,
                request);
    }

    private static void requireTemporaryMotionSyncTrack(final ProjectedTrack track) {
        if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + track.kind);
        }
    }

    private static Object trackGuidObject(final ProjectedTrack track) {
        final Object rawGuid =
                track.core.handles().trackCurve().trackSourceGuid().invoke(track.trackSource);
        if (rawGuid == null) {
            throw track.core.unavailable("Editor animation track guid is unavailable.");
        }
        return rawGuid;
    }
}
