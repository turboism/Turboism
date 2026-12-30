package dev.turboism.mapping.verification;

import java.util.Set;

/** Exact-version trust roots for the typed Editor file commands. */
public final class EditorFileCommandsVerificationManifest {
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-editor-file-commands.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-ui.file-commands";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-command.file.app-controller.instance",
            "cubism.editor-command.canvas.current-view-context",
            "cubism.editor-command.canvas.modeling-view",
            "cubism.editor-command.canvas.modeling-doc",
            "cubism.editor-command.canvas.scene-view",
            "cubism.editor-command.canvas.scene-doc",
            "cubism.editor-command.file.scene-document",
            "cubism.editor-command.file.scene-content",
            "cubism.editor-command.file.save-scene",
            "cubism.editor-command.file.save-model",
            "cubism.editor-command.file.open-model",
            "cubism.editor-command.canvas.model-source",
            "cubism.editor-command.file.model.all-objects",
            "cubism.editor-command.file.model.all-parts",
            "cubism.editor-command.file.model.all-parameters",
            "cubism.editor-command.file.model.update-param-instance",
            "cubism.editor-command.file.object.get-id",
            "cubism.editor-command.file.object.get-name",
            "cubism.editor-command.file.object.set-name",
            "cubism.editor-command.file.param.get-id",
            "cubism.editor-command.file.param.get-name",
            "cubism.editor-command.file.param.set-name",
            "cubism.editor-command.file.param.get-min",
            "cubism.editor-command.file.param.set-min",
            "cubism.editor-command.file.param.get-default",
            "cubism.editor-command.file.param.set-default",
            "cubism.editor-command.file.param.get-max",
            "cubism.editor-command.file.param.set-max",
            "cubism.editor-command.file.param.is-repeat",
            "cubism.editor-command.file.param.set-repeat",
            "cubism.editor-command.file.param.get-description",
            "cubism.editor-command.file.param.set-description",
            "cubism.editor-command.file.physics.settings-set",
            "cubism.editor-command.file.physics.verified-set",
            "cubism.editor-command.file.physics.exporter-create",
            "cubism.editor-command.file.physics.export-json",
            "cubism.editor-command.file.scene.animation",
            "cubism.editor-command.file.animation.current-scene",
            "cubism.editor-command.file.animation.resource-manager",
            "cubism.editor-command.file.scene.all-tracks",
            "cubism.editor-command.file.scene.movie-info",
            "cubism.editor-command.file.movie-info.fps",
            "cubism.editor-command.file.movie-info.duration",
            "cubism.editor-command.file.movie-info.set-bezier-restricted",
            "cubism.editor-command.file.track.live2d-model",
            "cubism.editor-command.file.track.motion-exportable",
            "cubism.editor-command.file.track.reset-model",
            "cubism.editor-command.file.track.resource-ref",
            "cubism.editor-command.file.resource.linked-model",
            "cubism.editor-command.file.resource.linked-model-create",
            "cubism.editor-command.file.resource.file-base",
            "cubism.editor-command.file.resource.set-src-file",
            "cubism.editor-command.file.resource.fire-reload",
            "cubism.editor-command.file.resource-ref.reload",
            "cubism.editor-command.file.resource.linked-model-reload",
            "cubism.editor-command.file.resource.reload-context-companion",
            "cubism.editor-command.file.resource.reload-context-create",
            "cubism.editor-command.file.resource-manager.update-map",
            "cubism.editor-command.file.animation-content.scene-docs",
            "cubism.editor-command.file.scene-doc.scene-source",
            "cubism.editor-command.file.scene-source.is-export-motion-file",
            "cubism.editor-command.file.scene-source.scene-name",
            "cubism.editor-command.file.scene-source.guid",
            "cubism.editor-command.file.scene-source.tag",
            "cubism.editor-command.file.scene-source.set-tag",
            "cubism.editor-command.file.guid.value",
            "cubism.editor-command.file.scene-doc.edit-mode",
            "cubism.editor-command.file.scene-edit-mode.is-editing",
            "cubism.editor-command.file.scene-edit-mode.begin-edit",
            "cubism.editor-command.file.scene-edit-mode.end-edit",
            "cubism.editor-command.file.group-undo.add-edit",
            "cubism.editor-command.file.undo-factory.instance",
            "cubism.editor-command.file.undo-factory.create");
    /** Optional 5.2.00+ selector alias for resetting scene view contexts after model reload; absent on 5.0-5.1. */
    public static final Set<String> RESET_ALL_VIEW_CONTEXT_V52_ALIASES =
            Set.of("cubism.editor-command.file.scene-document.reset-all-view-context");

    /** Selector alias set {@code IMPORT_SCENE_ALIASES}. */
    public static final Set<String> IMPORT_SCENE_ALIASES = Set.of(
            "cubism.editor-command.file.import-scene.instance",
            "cubism.editor-command.file.import-scene.rebind-resources",
            "cubism.editor-command.file.serialize.get-xml-from-file",
            "cubism.editor-command.file.animation.class",
            "cubism.editor-command.file.animation.scenes",
            "cubism.editor-command.file.copy-param.mode-new-guid",
            "cubism.editor-command.file.copy-param.create",
            "cubism.editor-command.file.copy-param.drive",
            "cubism.editor-command.file.scene-source.deep-copy",
            "cubism.editor-command.file.animation-content.add-scene",
            "cubism.editor-command.file.animation-content.scene-docs",
            "cubism.editor-command.file.animation-content.delete-scene",
            "cubism.editor-command.file.animation-content.complete-pack",
            "cubism.editor-command.file.complete-pack.update-manager",
            "cubism.editor-command.file.update-manager.update-scene",
            "cubism.editor-command.file.animation-content.update-last-modified");
    /** Verified selector aliases required for native {@code .motion3.json} export across all reviewed versions. */
    public static final Set<String> EXPORT_MOTION_ALIASES = Set.of(
            "cubism.editor-command.file.motion.exporter-create", "cubism.editor-command.file.motion.export-json");
    /** Verified selector aliases required for Cubism's non-modal native CSV engine across all reviewed versions. */
    public static final Set<String> NATIVE_CSV_COMMON_ALIASES = Set.of(
            "cubism.editor-command.file.csv.instance",
            "cubism.editor-command.file.csv.object-header",
            "cubism.editor-command.file.csv.param-header",
            "cubism.editor-command.file.csv.type-handlers",
            "cubism.editor-command.file.csv.collect-object-rows",
            "cubism.editor-command.file.csv.parse-object-row",
            "cubism.editor-command.file.csv.parse-param-row",
            "cubism.editor-command.file.csv.apply-param-group",
            "cubism.editor-command.file.csv.apply-param",
            "cubism.editor-command.file.csv.refresh-document",
            "cubism.editor-command.file.csv.object-row.guid",
            "cubism.editor-command.file.csv.object-row.type",
            "cubism.editor-command.file.csv.object-row.id",
            "cubism.editor-command.file.csv.object-row.name",
            "cubism.editor-command.file.csv.param-row.guid",
            "cubism.editor-command.file.csv.param-row.type",
            "cubism.editor-command.file.csv.param-row.id",
            "cubism.editor-command.file.csv.param-row.name",
            "cubism.editor-command.file.csv.param-row.min",
            "cubism.editor-command.file.csv.param-row.default",
            "cubism.editor-command.file.csv.param-row.max",
            "cubism.editor-command.file.csv.handler.apply",
            "cubism.editor-command.file.model.root-part",
            "cubism.editor-command.file.part.children",
            "cubism.editor-command.file.model.handler",
            "cubism.editor-command.file.model-handler.id-table",
            "cubism.editor-command.file.id-table.all-ids",
            "cubism.editor-command.file.id-validator.instance",
            "cubism.editor-command.file.id-validator.is-valid",
            "cubism.editor-command.file.object.get-guid",
            "cubism.editor-command.file.param-set.companion",
            "cubism.editor-command.file.param-set.groups",
            "cubism.editor-command.file.param-set.params",
            "cubism.editor-command.file.param-group-guid.companion",
            "cubism.editor-command.file.param-group-guid.root",
            "cubism.editor-command.file.param-group.guid",
            "cubism.editor-command.file.param-group.id",
            "cubism.editor-command.file.param-group.name",
            "cubism.editor-command.file.param-group.label-color",
            "cubism.editor-command.file.param-group.visibility-color",
            "cubism.editor-command.file.label-color.type",
            "cubism.editor-command.file.param.guid",
            "cubism.editor-command.file.param.parent-group",
            "cubism.editor-command.file.modeling-doc.edit-mode",
            "cubism.editor-command.file.modeling-doc.complete-pack",
            "cubism.editor-command.file.complete-pack.update-parameter",
            "cubism.editor-command.file.group-undo.undo",
            "cubism.editor-command.file.param-group-id.id-string",
            "cubism.editor-command.file.param-id.id-string");
    /** Native 6-argument CSV object filter constructor used on Cubism 5.0.00–5.2.03. */
    public static final Set<String> NATIVE_CSV_FILTER_V50_ALIASES =
            Set.of("cubism.editor-command.file.csv.filter-create-v50");
    /** Native 7-argument CSV object filter constructor (with Alias) used on Cubism 5.3.00+. */
    public static final Set<String> NATIVE_CSV_FILTER_V53_ALIASES =
            Set.of("cubism.editor-command.file.csv.filter-create-v53");
    /** Verified result-wrapper selector aliases used by native {@code .motion3.json} export on Cubism 5.3.00+. */
    public static final Set<String> EXPORT_MOTION_V53_RESULT_ALIASES =
            Set.of("cubism.editor-command.file.motion.result-success", "cubism.editor-command.file.motion.result-json");
    /** Verified selector aliases required for native {@code .motion3.json} import across all reviewed versions. */
    public static final Set<String> IMPORT_MOTION_COMMON_ALIASES = Set.of(
            "cubism.editor-command.file.motion.importer-instance",
            "cubism.editor-command.file.motion.import-json",
            "cubism.editor-command.file.motion.import-result-duration",
            "cubism.editor-command.file.motion.import-result-bezier-restricted");
    /** Verified callback selector aliases used by native {@code .motion3.json} import on Cubism 5.3.04+. */
    public static final Set<String> IMPORT_MOTION_V5304_ALIASES = Set.of(
            "cubism.editor-command.file.motion.import-callback",
            "cubism.editor-command.file.motion.import-callback-version",
            "cubism.editor-command.file.motion.import-callback-error");
    /** Verified selector aliases required for non-modal scene media export (video, animated GIF, PNG sequence). */
    public static final Set<String> EXPORT_MEDIA_ALIASES = Set.of(
            "cubism.editor-command.file.media.app-ctrl-instance",
            "cubism.editor-command.file.media.scene-width",
            "cubism.editor-command.file.media.scene-height",
            "cubism.editor-command.file.media.canvas-create",
            "cubism.editor-command.file.media.array-list-create",
            "cubism.editor-command.file.media.frame-time-create",
            "cubism.editor-command.file.media.frame-time-set",
            "cubism.editor-command.file.media.render-ctx-create",
            "cubism.editor-command.file.media.render-ctx-dispose",
            "cubism.editor-command.file.media.render-ctx-render-frame",
            "cubism.editor-command.file.media.writable-image.buffered-image",
            "cubism.editor-command.file.media.image-unpremultiply.instance",
            "cubism.editor-command.file.media.image-unpremultiply.apply",
            "cubism.editor-command.file.media.writable-image.write-image",
            "cubism.editor-command.file.media.progress-monitor.default",
            "cubism.editor-command.file.media.export-gif");
    /** Verified selector aliases required for audio-mixed scene video export across all reviewed versions. */
    public static final Set<String> EXPORT_MEDIA_AUDIO_ALIASES = Set.of(
            "cubism.editor-command.file.media.sound-track",
            "cubism.editor-command.file.media.sound-track.default-volume",
            "cubism.editor-command.file.media.sound-track.start-frame",
            "cubism.editor-command.file.media.track.is-sound-track",
            "cubism.editor-command.file.media.track.mute",
            "cubism.editor-command.file.media.track.visible-in-hierarchy",
            "cubism.editor-command.file.media.track.solo-or-visible",
            "cubism.editor-command.file.media.track.start",
            "cubism.editor-command.file.media.track.internal-offset",
            "cubism.editor-command.file.media.track.duration",
            "cubism.editor-command.file.media.track.is-repeat",
            "cubism.editor-command.file.media.track.sound-effect",
            "cubism.editor-command.file.media.linked-track.resource-ref",
            "cubism.editor-command.file.media.resource-ref.src-file",
            "cubism.editor-command.file.media.sound-effect.attr-volume",
            "cubism.editor-command.file.media.attr-volume.double-value",
            "cubism.editor-command.file.media.attr-volume.key-frames",
            "cubism.editor-command.file.scene.all-sound-tracks",
            "cubism.editor-command.file.media.sound-track-entry.track",
            "cubism.editor-command.file.media.sound-track-entry.parent-scene-track",
            "cubism.editor-command.file.media.sound-track-entry.effective-start-frame");
    /** Verified selector aliases required for non-modal {@code CREATE_SCENE_FROM_SOUNDS} execution. */
    public static final Set<String> CREATE_SCENE_FROM_SOUNDS_ALIASES = Set.of(
            "cubism.editor-command.file.animation.resource-manager",
            "cubism.editor-command.file.resource-manager.get-resource-for",
            "cubism.editor-command.file.resource-manager.root-group",
            "cubism.editor-command.file.resource.linked-sound",
            "cubism.editor-command.file.resource.linked-sound-create",
            "cubism.editor-command.file.resource-group.add",
            "cubism.editor-command.file.create-scene-from-sounds.instance",
            "cubism.editor-command.file.create-scene-from-sounds.execute");
    /** Verified selector aliases required for dialog-free {@code EXPORT_COLLECTED_ANIMATION} execution. */
    public static final Set<String> EXPORT_COLLECTED_ANIMATION_ALIASES = Set.of(
            "cubism.editor-command.file.animation.save-animation",
            "cubism.editor-command.file.animation.name",
            "cubism.editor-command.file.animation.file",
            "cubism.editor-command.file.resource-manager.ref-list",
            "cubism.editor-command.file.resource-data.ref",
            "cubism.editor-command.file.resource.get-src-file",
            "cubism.editor-command.file.resource.linked-guide-images",
            "cubism.editor-command.file.resource.linked-moc3",
            "cubism.editor-command.file.serialize.instance",
            "cubism.editor-command.file.serialize.write-xml",
            "cubism.editor-command.file.serialize.read-xml");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        if (ReviewedHostArtifacts.CUBISM_5_0_00.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.00-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_00_VERSION,
                    "${record:cubism-5.0.00-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_00.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.00-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_01.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.01-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_01_VERSION,
                    "${record:cubism-5.0.01-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_01.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.01-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_02.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.02-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_02_VERSION,
                    "${record:cubism-5.0.02-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_02.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.02-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_03.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.03-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_03_VERSION,
                    "${record:cubism-5.0.03-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_03.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.03-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_04.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.04-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_04_VERSION,
                    "${record:cubism-5.0.04-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_04.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.04-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_05.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.05-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_05_VERSION,
                    "${record:cubism-5.0.05-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_05.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.05-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_06.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.0.06-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_0_06_VERSION,
                    "${record:cubism-5.0.06-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_0_06.size(),
                    artifact.sha256(),
                    "${record:cubism-5.0.06-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_00.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.1.00-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_1_00_VERSION,
                    "${record:cubism-5.1.00-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_1_00.size(),
                    artifact.sha256(),
                    "${record:cubism-5.1.00-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_01.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.1.01-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_1_01_VERSION,
                    "${record:cubism-5.1.01-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_1_01.size(),
                    artifact.sha256(),
                    "${record:cubism-5.1.01-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_02.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.1.02-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_1_02_VERSION,
                    "${record:cubism-5.1.02-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_1_02.size(),
                    artifact.sha256(),
                    "${record:cubism-5.1.02-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_03.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.1.03-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_1_03_VERSION,
                    "${record:cubism-5.1.03-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_1_03.size(),
                    artifact.sha256(),
                    "${record:cubism-5.1.03-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_00.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.2.00-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_2_00_VERSION,
                    "${record:cubism-5.2.00-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_2_00.size(),
                    artifact.sha256(),
                    "${record:cubism-5.2.00-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_01.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.2.01-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_2_01_VERSION,
                    "${record:cubism-5.2.01-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_2_01.size(),
                    artifact.sha256(),
                    "${record:cubism-5.2.01-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_02.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.2.02-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_2_02_VERSION,
                    "${record:cubism-5.2.02-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_2_02.size(),
                    artifact.sha256(),
                    "${record:cubism-5.2.02-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_03.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.2.03-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_2_03_VERSION,
                    "${record:cubism-5.2.03-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_2_03.size(),
                    artifact.sha256(),
                    "${record:cubism-5.2.03-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_00.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.00-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_00_VERSION,
                    "${record:cubism-5.3.00-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_00.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.00-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_01.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.01-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_01_VERSION,
                    "${record:cubism-5.3.01-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_01.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.01-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_02.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.02-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                    "${record:cubism-5.3.02-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_02.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.02-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_03.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.03-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_03_VERSION,
                    "${record:cubism-5.3.03-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_03.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.03-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_04.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.04-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_04_VERSION,
                    "${record:cubism-5.3.04-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_04.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.04-editor-file-commands.json:adapterSliceId}");
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_05.equals(artifact)) {
            return manifest(
                    "${record:cubism-5.3.05-editor-file-commands.json:verificationId}",
                    ReviewedHostArtifacts.CUBISM_5_3_05_VERSION,
                    "${record:cubism-5.3.05-editor-file-commands.json:profileId}",
                    ReviewedHostArtifacts.CUBISM_5_3_05.size(),
                    artifact.sha256(),
                    "${record:cubism-5.3.05-editor-file-commands.json:adapterSliceId}");
        }
        throw new IllegalArgumentException("host artifact is not a reviewed Cubism editor-file-commands artifact");
    }

    /** Verified selector aliases required for modal-free {@code .cmp3} part package inspection, export, and import. */
    public static final Set<String> PART_PACKAGE_ALIASES = Set.of(
            "cubism.editor-command.file.part-package.constants-instance",
            "cubism.editor-command.file.part-package.file-extension",
            "cubism.editor-command.file.part-package.format-version",
            "cubism.editor-command.file.part-package.app-current-edit-mode",
            "cubism.editor-command.file.part-package.app-reset-texture-input",
            "cubism.editor-command.file.part-package.edit-mode-main",
            "cubism.editor-command.file.part-package.edit-mode-selector",
            "cubism.editor-command.file.part-package.selector-selected-objects",
            "cubism.editor-command.file.part-package.selector-clear",
            "cubism.editor-command.file.part-package.selector-add",
            "cubism.editor-command.file.part-package.part-source",
            "cubism.editor-command.file.part-package.part-all-descendants",
            "cubism.editor-command.file.part-package.data-class",
            "cubism.editor-command.file.part-package.data-companion",
            "cubism.editor-command.file.part-package.data-copy-objects",
            "cubism.editor-command.file.part-package.data-params-copied",
            "cubism.editor-command.file.part-package.data-target-deformers",
            "cubism.editor-command.file.part-package.data-params-deformers",
            "cubism.editor-command.file.part-package.data-model-images",
            "cubism.editor-command.file.part-package.data-raw-images",
            "cubism.editor-command.file.part-package.data-texture-atlases",
            "cubism.editor-command.file.part-package.data-brushes",
            "cubism.editor-command.file.part-package.companion-export",
            "cubism.editor-command.file.part-package.companion-import",
            "cubism.editor-command.file.part-package.clipboard-context-create",
            "cubism.editor-command.file.part-package.serializer-instance",
            "cubism.editor-command.file.part-package.serializer-compress-fast",
            "cubism.editor-command.file.part-package.serializer-write-file",
            "cubism.editor-command.file.part-package.serializer-read-file",
            "cubism.editor-command.file.part-package.archive-reader-create",
            "cubism.editor-command.file.part-package.archive-reader-first-by-tag",
            "cubism.editor-command.file.part-package.archive-reader-close",
            "cubism.editor-command.file.part-package.archive-format-instance",
            "cubism.editor-command.file.part-package.archive-format-tag-main-xml",
            "cubism.editor-command.file.part-package.serialize-def-instance",
            "cubism.editor-command.file.part-package.serialize-def-version-key");

    private static PinnedVerifiedResolverWorkflow.Manifest manifest(
            String verificationId, String version, String profile, long size, String artifactSha256, String sliceId) {
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);
        aliases.addAll(EXPORT_MOTION_ALIASES);
        aliases.addAll(IMPORT_MOTION_COMMON_ALIASES);
        aliases.addAll(EXPORT_MEDIA_ALIASES);
        aliases.addAll(EXPORT_MEDIA_AUDIO_ALIASES);
        aliases.addAll(CREATE_SCENE_FROM_SOUNDS_ALIASES);
        aliases.addAll(EXPORT_COLLECTED_ANIMATION_ALIASES);
        aliases.addAll(PART_PACKAGE_ALIASES);
        aliases.addAll(NATIVE_CSV_COMMON_ALIASES);
        if (version.compareTo("5.0.03") >= 0) {
            aliases.addAll(IMPORT_SCENE_ALIASES);
        }
        if (version.compareTo("5.2.00") >= 0) {
            aliases.addAll(RESET_ALL_VIEW_CONTEXT_V52_ALIASES);
        }
        if (version.compareTo("5.3.00") >= 0) {
            aliases.addAll(EXPORT_MOTION_V53_RESULT_ALIASES);
            aliases.addAll(NATIVE_CSV_FILTER_V53_ALIASES);
        } else {
            aliases.addAll(NATIVE_CSV_FILTER_V50_ALIASES);
        }
        if (version.compareTo("5.3.04") >= 0) {
            aliases.addAll(IMPORT_MOTION_V5304_ALIASES);
        }
        return new PinnedVerifiedResolverWorkflow.Manifest(
                verificationId,
                version,
                profile,
                size,
                artifactSha256,
                sliceId,
                Set.of(CAPABILITY_ID),
                Set.copyOf(aliases));
    }

    private EditorFileCommandsVerificationManifest() {}
}
