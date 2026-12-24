package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDeformerInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueInspectorSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact-version Inspector writes for Deformer and Glue editor objects. */
final class EditorObjectInspectorAccess {

    private static final String OPERATION_ID = "cubism.object.inspector-write";
    private static final String CHANGE_TARGET_ACTION = "Turboism: Change Deformer Target";

    /** Envelope refresh shared by the Inspector writes: both palettes, the canvas and dirty state. */
    private static final Set<EditorRefreshRequirement> INSPECTOR_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private final VerifiedMemberResolver resolver;
    private final EditorObjectReadAccess.CurrentGuard currentGuard;
    private final EditorObjectReadCore core;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;

    EditorObjectInspectorAccess(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = resolver;
        this.currentGuard = currentGuard;
        this.core = core;
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        this.authoringWriter = authoringWriter;
    }

    // ===== Editor Inspector family writes: Deformer and Glue =====

    void setDeformerName(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final String name) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setDeformerName(identity, modelSource, model, ref, name);
                return null;
            });
            return;
        }
        requireDeformerInspectorAuthorization();
        final DeformerRef value = core.currentDeformer(identity, modelSource, model, ref);
        final String requested = Objects.requireNonNull(name, "name");
        if (requested.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (requested.equals(core.objectName(value.source(), value.id()))) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set Deformer Name",
                () -> resolver.invoke("cubism.editor-model.deformer-source.set-local-name", value.source(), requested),
                () -> requested.equals(core.objectName(value.source(), value.id())));
    }

    void setDeformerId(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final DeformerId id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setDeformerId(identity, modelSource, model, ref, id);
                return null;
            });
            return;
        }
        requireDeformerInspectorAuthorization();
        final DeformerRef value = core.currentDeformer(identity, modelSource, model, ref);
        final String newId = Objects.requireNonNull(id, "id").value();
        if (newId.equals(value.id())) return;
        if (newId.isEmpty()) throw new IllegalArgumentException("id must not be blank");
        if (!InspectorIdRules.isValidCubismId(newId)) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + newId);
        }
        if (duplicateObjectId(identity, modelSource, model, newId)) {
            throw new IllegalArgumentException("Cubism object ID is already present: " + newId);
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set Deformer ID",
                () -> {
                    final Object hostId = resolver.construct("cubism.editor-model.deformer-id.create", newId);
                    resolver.invoke("cubism.editor-model.deformer-source.set-id", value.source(), hostId);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())));
    }

    void setDeformerTarget(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final Optional<DeformerId> target) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setDeformerTarget(identity, modelSource, model, ref, target);
                return null;
            });
            return;
        }
        requireDeformerInspectorAuthorization();
        final DeformerRef value = core.currentDeformer(identity, modelSource, model, ref);
        final Optional<DeformerId> requested = Objects.requireNonNull(target, "target");
        final boolean detach = requested.isEmpty();
        if (!detach && requested.orElseThrow().value().equals(value.id())) {
            throw new IllegalArgumentException("a Deformer cannot target itself");
        }
        final Object targetSource;
        final Object targetGuid;
        if (detach) {
            targetSource = null;
            targetGuid = rootDeformerGuid();
        } else {
            final String targetId = requested.orElseThrow().value();
            targetSource = core.deformerRefs(identity, modelSource, model).stream()
                    .filter(candidate -> candidate.id().equals(targetId))
                    .map(DeformerRef::source)
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Cubism Deformer is absent from the active model: " + targetId));
            if (targetIsDescendantOf(value.source(), targetSource)) {
                throw new IllegalArgumentException("a Deformer cannot target its own descendant: " + targetId);
            }
            targetGuid = resolver.invoke("cubism.editor-model.deformer-source.guid", targetSource);
        }
        final Object currentGuid = resolver.invoke("cubism.editor-model.deformer-source.guid", value.source());
        if (currentGuid == targetGuid) return;
        if (targetSource != null && hierarchyEditAccess != null && hierarchyEditAccess.relationCaptureAvailable()) {
            hierarchyEditAccess.setParent(
                    identity, modelSource, model, value.source(), targetSource, true, -1, "Deformer");
            return;
        }
        changeDeformerTarget(modelSource, model, value.source(), targetSource, targetGuid);
    }

    void setDeformerMultiplyColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final Color color) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setDeformerMultiplyColor(identity, modelSource, model, ref, color);
                return null;
            });
            return;
        }
        setDeformerColor(identity, modelSource, model, ref, color, true);
    }

    void setDeformerScreenColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final Color color) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setDeformerScreenColor(identity, modelSource, model, ref, color);
                return null;
            });
            return;
        }
        setDeformerColor(identity, modelSource, model, ref, color, false);
    }

    void setGlueName(
            final String identity, final Object modelSource, final Object model, final GlueRef ref, final String name) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setGlueName(identity, modelSource, model, ref, name);
                return null;
            });
            return;
        }
        requireGlueInspectorAuthorization();
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        final String requested = Objects.requireNonNull(name, "name");
        if (requested.isEmpty()) throw new IllegalArgumentException("name must not be empty");
        if (requested.equals(glueName(value))) return;
        final Object original = rawGlueName(value.source());
        writeGlueContribution(
                identity,
                modelSource,
                model,
                value.source(),
                "Turboism: Set Glue Name",
                "cubism.glue.name.set",
                "name",
                original == null ? "<unset>" : (String) original,
                requested,
                () -> {
                    resolver.invoke("cubism.editor-model.glue-source.set-local-name", value.source(), requested);
                    verifyModel(modelSource);
                },
                () -> requested.equals(rawGlueName(value.source())),
                () -> {
                    resolver.invoke("cubism.editor-model.glue-source.set-local-name", value.source(), original);
                    verifyModel(modelSource);
                },
                () -> Objects.equals(original, rawGlueName(value.source())));
    }

    void setGlueId(
            final String identity, final Object modelSource, final Object model, final GlueRef ref, final GlueId id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setGlueId(identity, modelSource, model, ref, id);
                return null;
            });
            return;
        }
        requireGlueInspectorAuthorization();
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        final String newId = Objects.requireNonNull(id, "id").value();
        if (newId.equals(value.id())) return;
        if (newId.isEmpty()) throw new IllegalArgumentException("id must not be blank");
        if (!InspectorIdRules.isValidCubismId(newId)) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + newId);
        }
        if (duplicateObjectId(identity, modelSource, model, newId)) {
            throw new IllegalArgumentException("Cubism object ID is already present: " + newId);
        }
        final String original = value.id();
        writeGlueContribution(
                identity,
                modelSource,
                model,
                value.source(),
                "Turboism: Set Glue ID",
                "cubism.glue.id.set",
                "id",
                original,
                newId,
                () -> {
                    setGlueIdValue(value.source(), newId);
                    // ID-keyed native instance lookup must observe the new identity even inside an
                    // ambient transaction; the root's deferred refresh is too late for child readback.
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())),
                () -> {
                    setGlueIdValue(value.source(), original);
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> original.equals(core.objectId(value.source())));
    }

    void setGlueIntensity(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef ref,
            final float intensity) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setGlueIntensity(identity, modelSource, model, ref, intensity);
                return null;
            });
            return;
        }
        requireGlueInspectorAuthorization();
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        if (!Float.isFinite(intensity)) throw new IllegalArgumentException("intensity must be finite");
        if (intensity < 0.0F || intensity > 1.0F) {
            throw new IllegalArgumentException("intensity must be within [0,1]");
        }
        final Object form = glueForm(identity, modelSource, model, value);
        final float original =
                number(resolver.invoke("cubism.editor-model.glue-form.intensity", form), "Glue intensity");
        if (Float.compare(original, intensity) == 0) return;
        writeGlueContribution(
                identity,
                modelSource,
                model,
                value.source(),
                "Turboism: Set Glue Intensity",
                "cubism.glue.intensity.set",
                "intensity",
                Float.toString(original),
                Float.toString(intensity),
                () -> resolver.invoke("cubism.editor-model.glue-form.set-intensity", form, Float.valueOf(intensity)),
                () -> Float.compare(
                                number(
                                        resolver.invoke("cubism.editor-model.glue-form.intensity", form),
                                        "Glue intensity"),
                                intensity)
                        == 0,
                () -> resolver.invoke("cubism.editor-model.glue-form.set-intensity", form, Float.valueOf(original)),
                () -> Float.compare(
                                number(
                                        resolver.invoke("cubism.editor-model.glue-form.intensity", form),
                                        "Glue intensity"),
                                original)
                        == 0);
    }

    void setGlueDrawableA(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef ref,
            final ArtMeshId id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setGlueDrawableA(identity, modelSource, model, ref, id);
                return null;
            });
            return;
        }
        setGlueDrawable(identity, modelSource, model, ref, id, true);
    }

    void setGlueDrawableB(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef ref,
            final ArtMeshId id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setGlueDrawableB(identity, modelSource, model, ref, id);
                return null;
            });
            return;
        }
        setGlueDrawable(identity, modelSource, model, ref, id, false);
    }

    float glueIntensity(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        return number(
                resolver.invoke(
                        "cubism.editor-model.glue-form.intensity", glueForm(identity, modelSource, model, value)),
                "Glue intensity");
    }

    List<GlueVertexBinding> glueVertexBindings(
            final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism Glue vertex bindings read", () -> glueVertexBindings(identity, modelSource, model, ref));
        }
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        return new EditorGlueVertexBindingCodec(resolver).read(value.source());
    }

    void setGlueVertexBindings(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef ref,
            final List<GlueVertexBinding> bindings) {
        Objects.requireNonNull(bindings, "bindings");
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism Glue vertex bindings write", () -> {
                setGlueVertexBindings(identity, modelSource, model, ref, bindings);
                return null;
            });
            return;
        }
        final EditorGlueVertexBindingCodec codec = new EditorGlueVertexBindingCodec(resolver);
        codec.requireWriteAuthorized();
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        final Object drawableASource =
                resolver.invoke("cubism.editor-model.glue-source.target-art-mesh-a", value.source());
        final Object drawableBSource =
                resolver.invoke("cubism.editor-model.glue-source.target-art-mesh-b", value.source());
        final EditorGlueVertexBindingCodec.Encoded desired = codec.encode(drawableASource, drawableBSource, bindings);
        final EditorGlueVertexBindingCodec.Encoded original = codec.snapshotRaw(value.source());
        if (original.sameAs(desired)) return;
        final EditorGlueAuthoringReadAccess snapshotReader = new EditorGlueAuthoringReadAccess(resolver);
        final GlueAuthoringSnapshot beforeSnapshot =
                snapshotReader.isAuthorized() ? snapshotReader.read(new GlueId(value.id()), value.source()) : null;
        writeGlueContribution(
                identity,
                modelSource,
                model,
                value.source(),
                "Turboism: Set Glue Vertex Bindings",
                "cubism.glue.vertex-bindings.set",
                "vertexBindings",
                Integer.toString(original.bindVertexUids().length / 2),
                Integer.toString(desired.bindVertexUids().length / 2),
                () -> {
                    codec.writeRaw(value.source(), desired);
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                },
                () -> codec.matchesRaw(value.source(), desired),
                () -> {
                    codec.writeRaw(value.source(), original);
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                },
                () -> codec.matchesRaw(value.source(), original)
                        && (beforeSnapshot == null
                                || snapshotReader
                                        .read(new GlueId(value.id()), value.source())
                                        .equals(beforeSnapshot)));
    }

    String glueName(final GlueRef ref) {
        final Object value = rawGlueName(ref.source());
        if (value == null) return ref.id();
        final String name = (String) value;
        return name.isBlank() ? ref.id() : name;
    }

    private Object rawGlueName(final Object source) {
        final Object value = resolver.invoke("cubism.editor-model.glue-source.local-name", source);
        if (value != null && !(value instanceof String)) {
            throw unavailable("Editor Glue name is invalid.");
        }
        return value;
    }

    private void setGlueIdValue(final Object source, final String id) {
        final Object hostId = resolver.construct("cubism.editor-model.glue-id.create", id);
        resolver.invoke("cubism.editor-model.glue-source.set-id", source, hostId);
    }

    private void setDeformerColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef ref,
            final Color color,
            final boolean multiply) {
        requireDeformerInspectorAuthorization();
        final DeformerRef value = core.currentDeformer(identity, modelSource, model, ref);
        final Color requested = Objects.requireNonNull(color, "color");
        requireColorChannels(requested);
        requireColorSupportVersion(modelSource);
        final Object form = core.deformerForm(value.instance());
        final Object hostColor = resolver.invoke(
                multiply
                        ? "cubism.editor-model.deformer-form.multiply-color"
                        : "cubism.editor-model.deformer-form.screen-color",
                form);
        if (hostColor == null) throw unavailable("Editor Deformer color is unavailable.");
        if (sameColor(hostColor, requested)) return;
        writeInspector(
                modelSource,
                value.source(),
                multiply ? "Turboism: Set Deformer Multiply Color" : "Turboism: Set Deformer Screen Color",
                () -> {
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-red", hostColor, Float.valueOf(requested.red()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-green", hostColor, Float.valueOf(requested.green()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-blue", hostColor, Float.valueOf(requested.blue()));
                    resolver.invoke(
                            "cubism.editor-model.float-color.set-alpha", hostColor, Float.valueOf(requested.alpha()));
                },
                () -> sameColor(hostColor, requested));
    }

    private void setGlueDrawable(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef ref,
            final ArtMeshId id,
            final boolean targetA) {
        requireGlueInspectorAuthorization();
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        final ArtMeshId requested = Objects.requireNonNull(id, "id");
        final Object targetSource = core.artMeshes(identity, modelSource, model).stream()
                .filter(candidate -> candidate.id().equals(requested.value()))
                .map(ObjectRef::source)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Cubism ArtMesh is absent from the active model: " + requested.value()));
        final Object current = resolver.invoke(
                targetA
                        ? "cubism.editor-model.glue-source.target-art-mesh-a"
                        : "cubism.editor-model.glue-source.target-art-mesh-b",
                value.source());
        if (current == targetSource) return;
        final Object targetGuid = resolver.invoke("cubism.editor-model.art-mesh-source.guid", targetSource);
        final Object originalGuid = resolver.invoke("cubism.editor-model.art-mesh-source.guid", current);
        final String readAlias = targetA
                ? "cubism.editor-model.glue-source.target-art-mesh-a"
                : "cubism.editor-model.glue-source.target-art-mesh-b";
        final String writeAlias = targetA
                ? "cubism.editor-model.glue-source.set-target-art-mesh-a"
                : "cubism.editor-model.glue-source.set-target-art-mesh-b";
        writeGlueContribution(
                identity,
                modelSource,
                model,
                value.source(),
                targetA ? "Turboism: Set Glue Drawable A" : "Turboism: Set Glue Drawable B",
                targetA ? "cubism.glue.drawable-a.set" : "cubism.glue.drawable-b.set",
                targetA ? "drawableA" : "drawableB",
                core.objectId(current),
                requested.value(),
                () -> resolver.invoke(writeAlias, value.source(), targetGuid),
                () -> resolver.invoke(readAlias, value.source()) == targetSource,
                () -> resolver.invoke(writeAlias, value.source(), originalGuid),
                () -> resolver.invoke(readAlias, value.source()) == current);
    }

    private void writeGlueContribution(
            final String identity,
            final Object modelSource,
            final Object model,
            final Object objectSource,
            final String action,
            final String operationId,
            final String property,
            final String before,
            final String after,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Glue inspector write");
        currentGuard.requireCurrent(identity, model);
        if (authoringCoordinator == null) {
            writeInspector(modelSource, objectSource, action, mutation, applied);
            return;
        }
        final EditorAuthoringTransactionCoordinator.Binding binding =
                Objects.requireNonNull(authoringBinding.get(), "authoringBinding");
        if (!identity.equals(binding.modelIdentity())) {
            throw new IllegalStateException("Glue reference is stale for the active authoring binding.");
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        identity + ":glue@" + Integer.toHexString(System.identityHashCode(objectSource)),
                        action,
                        (edit, transactionLabel) -> admitGlueUndo(edit, modelSource, objectSource, transactionLabel),
                        mutation,
                        applied,
                        compensation,
                        restored,
                        EnumSet.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.DEFORMER_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                action,
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.turboism(binding.pluginId(), operationId),
                                java.util.List.of(new HistoryTarget(
                                        "GLUE",
                                        java.util.Optional.of(core.objectId(objectSource)),
                                        java.util.Optional.empty())),
                                java.util.List.of(HistoryChange.set(0, property, before, after)),
                                Optional.empty(),
                                Optional.empty())));
    }

    private void admitGlueUndo(
            final Object edit, final Object modelSource, final Object objectSource, final String transactionLabel) {
        final Object handler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                handler,
                transactionLabel);
        final Object accepted = resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the Editor Glue Undo entry.");
        }
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    void setArtPathName(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final String name) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathName(identity, modelSource, model, ref, name);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final String requested = Objects.requireNonNull(name, "name");
        if (requested.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (requested.equals(core.objectName(value.source(), value.id()))) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Name",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.parameter-controllable-source.set-local-name", value.source(), requested),
                () -> requested.equals(core.objectName(value.source(), value.id())));
    }

    void setArtPathId(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final ArtPathId id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathId(identity, modelSource, model, ref, id);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final String newId = Objects.requireNonNull(id, "id").value();
        if (newId.equals(value.id())) return;
        if (newId.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (!InspectorIdRules.isValidCubismId(newId)) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + newId);
        }
        if (duplicateObjectId(identity, modelSource, model, newId)) {
            throw new IllegalArgumentException("Cubism object ID is already present: " + newId);
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath ID",
                true,
                () -> {
                    final Object hostId = resolver.construct("cubism.editor-model.drawable-id.create", newId);
                    resolver.invoke("cubism.editor-model.drawable-source.set-id", value.source(), hostId);
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())));
    }

    void setArtPathVisible(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final boolean visible) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathVisible(identity, modelSource, model, ref, visible);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final boolean current = core.sourceFlag(
                "cubism.editor-model.parameter-controllable-source.visible", value.source(), "ArtPath visibility");
        if (current == visible) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Visibility",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.parameter-controllable-source.set-visible",
                        value.source(),
                        Boolean.valueOf(visible)),
                () -> core.sourceFlag(
                                "cubism.editor-model.parameter-controllable-source.visible",
                                value.source(),
                                "ArtPath visibility")
                        == visible);
    }

    void setArtPathLocked(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final boolean locked) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathLocked(identity, modelSource, model, ref, locked);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final boolean current = core.sourceFlag(
                "cubism.editor-model.parameter-controllable-source.locked", value.source(), "ArtPath lock state");
        if (current == locked) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Lock State",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.parameter-controllable-source.set-locked",
                        value.source(),
                        Boolean.valueOf(locked)),
                () -> core.sourceFlag(
                                "cubism.editor-model.parameter-controllable-source.locked",
                                value.source(),
                                "ArtPath lock state")
                        == locked);
    }

    void setArtPathOpacity(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final float opacity) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathOpacity(identity, modelSource, model, ref, opacity);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (!Float.isFinite(opacity)) throw new IllegalArgumentException("opacity must be finite");
        if (opacity < 0.0F || opacity > 1.0F) {
            throw new IllegalArgumentException("opacity must be within [0,1]");
        }
        final Object form = core.artPathForm(model, value.source());
        final float current =
                number(resolver.invoke("cubism.editor-model.drawable-form.opacity", form), "ArtPath opacity");
        if (Float.compare(current, opacity) == 0) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Opacity",
                false,
                () -> resolver.invoke("cubism.editor-model.drawable-form.set-opacity", form, Float.valueOf(opacity)),
                () -> Float.compare(
                                number(
                                        resolver.invoke("cubism.editor-model.drawable-form.opacity", form),
                                        "ArtPath opacity"),
                                opacity)
                        == 0);
    }

    void setArtPathDrawOrder(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final int drawOrder) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathDrawOrder(identity, modelSource, model, ref, drawOrder);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be within [0,1000]");
        }
        final Object form = core.artPathForm(model, value.source());
        final int current =
                integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "ArtPath draw order");
        if (current == drawOrder) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Draw Order",
                false,
                () -> resolver.invoke(
                        "cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(drawOrder)),
                () -> integer(
                                resolver.invoke("cubism.editor-model.drawable-form.draw-order", form),
                                "ArtPath draw order")
                        == drawOrder);
    }

    void setArtPathControlPoints(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final List<ArtPathPoint> controlPoints) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathControlPoints(identity, modelSource, model, ref, controlPoints);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final List<ArtPathPoint> requested = List.copyOf(Objects.requireNonNull(controlPoints, "controlPoints"));
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("controlPoints must not be empty");
        }
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final Object form = core.artPathForm(model, value.source());
        final Object drawableGuid = resolver.invoke("cubism.editor-model.art-mesh-source.guid", value.source());
        final Object nativePoints = resolver.construct("cubism.editor-model.c-array-list.create");
        for (ArtPathPoint point : requested) {
            resolver.invoke(
                    "cubism.editor-model.c-array-list.add",
                    nativePoints,
                    core.buildNativeArtPathPoint(drawableGuid, point));
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Control Points",
                false,
                () -> resolver.invoke("cubism.editor-model.art-path-form.set-positions", form, nativePoints),
                () -> resolver.invoke("cubism.editor-model.art-path-form.positions", form) instanceof List<?> readBack
                        && readBack.size() == requested.size());
    }

    void setArtPathBrushGuid(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Optional<String> brushGuid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathBrushGuid(identity, modelSource, model, ref, brushGuid);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final Optional<String> raw = Objects.requireNonNull(brushGuid, "brushGuid");
        final Optional<String> normalized = raw.map(String::trim).filter(text -> !text.isEmpty());
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (normalized.equals(core.artPathBrushGuid(value.source()))) return;
        final Object nativeGuid = normalized
                .map(text -> resolver.construct("cubism.editor-model.art-path-brush-guid.create", text))
                .orElse(null);
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Brush",
                true,
                () -> resolver.invoke("cubism.editor-model.art-path-source.set-brush-guid", value.source(), nativeGuid),
                () -> normalized.equals(core.artPathBrushGuid(value.source())));
    }

    void setArtPathCurveType(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final String curveType) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathCurveType(identity, modelSource, model, ref, curveType);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final Object algorithm = core.resolveNativeLineAlgorithm(curveType);
        final String resolvedName = algorithm instanceof Enum<?> e ? e.name() : algorithm.toString();
        if (Optional.ofNullable(resolvedName).equals(core.artPathCurveType(value.source()))) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Curve Type",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.art-path-source.set-line-algorithm", value.source(), algorithm),
                () -> Optional.ofNullable(resolvedName).equals(core.artPathCurveType(value.source())));
    }

    void setArtPathClosed(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final boolean closed) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathClosed(identity, modelSource, model, ref, closed);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (core.artPathClosed(model, value.source()) == closed) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Closed",
                false,
                () -> resolver.invoke(
                        "cubism.editor-model.art-path-source.set-closed", value.source(), Boolean.valueOf(closed)),
                () -> core.artPathClosed(model, value.source()) == closed);
    }

    void setArtPathClippingMaskIds(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final List<ArtMeshId> maskIds) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathClippingMaskIds(identity, modelSource, model, ref, maskIds);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final List<ArtMeshId> requested = List.copyOf(Objects.requireNonNull(maskIds, "maskIds"));
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (requested.equals(core.artPathClippingMaskIds(identity, modelSource, model, value.source()))) return;
        final java.util.HashMap<String, Object> drawablesById = new java.util.HashMap<>();
        for (ObjectRef drawable : core.artMeshes(identity, modelSource, model)) {
            drawablesById.put(drawable.id(), drawable.source());
        }
        final Object nativeList = resolver.construct("cubism.editor-model.c-array-list.create");
        for (ArtMeshId maskId : requested) {
            final Object maskSource =
                    drawablesById.get(Objects.requireNonNull(maskId, "maskId").value());
            if (maskSource == null) {
                throw new IllegalArgumentException(
                        "Cubism ArtMesh clipping mask is absent from the active model: " + maskId.value());
            }
            resolver.invoke(
                    "cubism.editor-model.c-array-list.add",
                    nativeList,
                    resolver.invoke("cubism.editor-model.art-mesh-source.guid", maskSource));
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Clipping Masks",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-clip-guid-list", value.source(), nativeList),
                () -> requested.equals(core.artPathClippingMaskIds(identity, modelSource, model, value.source())));
    }

    void setArtPathInvertClippingMask(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final boolean inverted) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathInvertClippingMask(identity, modelSource, model, ref, inverted);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (core.artPathInvertClippingMask(value.source()) == inverted) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Invert Clipping Mask",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-inverted-mask",
                        value.source(),
                        Boolean.valueOf(inverted)),
                () -> core.artPathInvertClippingMask(value.source()) == inverted);
    }

    private void writeInspector(
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        writeInspector(modelSource, objectSource, action, false, mutation, verifyApplied);
    }

    private void writeInspector(
            final Object modelSource,
            final Object objectSource,
            final String action,
            final boolean artPathBasicSettings,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism inspector write");
        core.invalidateReadSnapshot();
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("object:" + core.objectId(objectSource) + ":" + action)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> {
                    if (artPathBasicSettings) {
                        admitArtPathBasicSettingsUndo(edit, modelSource, objectSource, action, app);
                    } else {
                        admitInspectorUndo(edit, modelSource, objectSource, action, app);
                    }
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .refresh(INSPECTOR_REFRESH)
                .build());
    }

    private void admitArtPathBasicSettingsUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Object app) {
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.art-path-source.create-undo-for-basic-settings", objectSource, action);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE), "Editor ArtPath");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    private void admitInspectorUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Object app) {
        final Object handler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit", handler, action);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE), "Editor Inspector");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    private void changeDeformerTarget(
            final Object modelSource,
            final Object model,
            final Object deformerSource,
            final Object targetSource,
            final Object targetGuid) {
        EditorHostThread.requireHostThread("Cubism inspector write");
        core.invalidateReadSnapshot();
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of("cubism.deformer.change-target", CHANGE_TARGET_ACTION)
                .subject("deformer:" + core.objectId(deformerSource) + ":target")
                .refusalLabel("Deformer.setTarget")
                .admit((edit, transactionLabel) -> {
                    final Object handler = resolver.invoke(
                            "cubism.editor-model.parameter-controllable-source.handler", deformerSource);
                    if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
                        throw unavailable("Editor Deformer Undo handler is unavailable.");
                    }
                    // Construct-and-redo: the factory applies the retarget and returns the Undo.
                    final Object changeUndo = resolver.invoke(
                            "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                            handler,
                            model,
                            targetGuid,
                            Boolean.FALSE);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, changeUndo, Boolean.TRUE),
                            "Deformer target");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                refreshBoth(app);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", changeUndo, listener);
                })
                .mutate(() -> {})
                .verifyApplied(() -> resolver.invoke(
                                "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                deformerSource)
                        == targetSource)
                .refresh(INSPECTOR_REFRESH)
                .build());
    }

    private void refreshBoth(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    private void verifyModel(final Object modelSource) {
        resolver.invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    private Object glueForm(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        core.currentGlue(identity, modelSource, model, ref);
        final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", ref.source());
        final Object instance = resolver.invoke("cubism.editor-model.model.get-object", model, idObject);
        if (instance == null) throw unavailable("Editor Glue instance is unavailable.");
        final Object form = resolver.invoke("cubism.editor-model.glue.current-keyform", instance);
        if (form == null) throw unavailable("Editor Glue current keyform is unavailable.");
        return form;
    }

    private boolean targetIsDescendantOf(final Object ownSource, final Object targetSource) {
        Object cursor = targetSource;
        int guard = 0;
        while (cursor != null) {
            if (cursor == ownSource) return true;
            cursor =
                    resolver.invoke("cubism.editor-model.parameter-controllable-source.target-deformer-source", cursor);
            if (++guard > 4096) {
                throw new IllegalStateException("Deformer ancestor chain is cyclic.");
            }
        }
        return false;
    }

    private Object rootDeformerGuid() {
        final Object companion = resolver.readStaticField("cubism.editor-model.deformer-guid.companion");
        return resolver.invoke("cubism.editor-model.deformer-guid.root", companion);
    }

    private boolean sameColor(final Object hostColor, final Color requested) {
        return number(resolver.invoke("cubism.editor-model.float-color.red", hostColor), "color red") == requested.red()
                && number(resolver.invoke("cubism.editor-model.float-color.green", hostColor), "color green")
                        == requested.green()
                && number(resolver.invoke("cubism.editor-model.float-color.blue", hostColor), "color blue")
                        == requested.blue()
                && number(resolver.invoke("cubism.editor-model.float-color.alpha", hostColor), "color alpha")
                        == requested.alpha();
    }

    private static void requireColorChannels(final Color color) {
        for (float channel : new float[] {color.red(), color.green(), color.blue(), color.alpha()}) {
            if (channel < 0.0F || channel > 1.0F) {
                throw new IllegalArgumentException("color channels must be within [0,1]");
            }
        }
    }

    private void requireColorSupportVersion(final Object modelSource) {
        final Object version = resolver.invoke("cubism.editor-model.model-source.target-version", modelSource);
        final Object number = resolver.invoke("cubism.editor-model.target-version.number", version);
        if (!(number instanceof Integer value) || value < InspectorIdRules.CUBISM_42_TARGET_VERSION) {
            throw new IllegalStateException(
                    "Deformer colors require a Cubism 4.2+ model target version (CUB3-3264/3265).");
        }
    }

    private boolean duplicateObjectId(
            final String identity, final Object modelSource, final Object model, final String candidate) {
        currentGuard.requireCurrent(identity, model);
        final java.util.ArrayList<String> collections = new java.util.ArrayList<>(List.of(
                "cubism.editor-model.model-source.parts",
                "cubism.editor-model.model-source.all-deformers",
                "cubism.editor-model.model-source.all-glues",
                "cubism.editor-model.model-source.all-art-meshes"));
        if (resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            collections.add("cubism.editor-model.model-source.all-art-paths");
        }
        for (String collectionAlias : collections) {
            final List<?> values =
                    list(resolver.invoke(collectionAlias, modelSource), "Editor object source collection");
            for (Object value : values) {
                final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", value);
                final String idText =
                        text(resolver.invoke("cubism.editor-model.id.value", idObject), "Editor object ID");
                if (idText.equals(candidate)) return true;
            }
        }
        return false;
    }

    private void requireDeformerInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorDeformerInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorDeformerInspectorSelectorContract.CAPABILITY_ID,
                EditorDeformerInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Deformer Inspector writes require exact verified host evidence.");
        }
    }

    private void requireGlueInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorGlueInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueInspectorSelectorContract.CAPABILITY_ID,
                EditorGlueInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Glue Inspector writes require exact verified host evidence.");
        }
    }

    private void requireArtPathInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath Inspector writes require exact verified Cubism 5.1+ host evidence.");
        }
    }

    private void requireArtPathAuthoringAuthorization() {
        requireArtPathInspectorAuthorization();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath authoring writes require exact verified Cubism 5.1+ host evidence.");
        }
    }
}
