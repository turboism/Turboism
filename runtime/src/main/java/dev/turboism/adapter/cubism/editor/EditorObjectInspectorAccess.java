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
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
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
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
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

    /** Envelope refresh for default ArtPath brush setting writes. */
    private static final Set<EditorRefreshRequirement> DEFAULT_BRUSH_REFRESH = Set.of(
            EditorRefreshRequirement.INSPECTOR, EditorRefreshRequirement.CANVAS, EditorRefreshRequirement.MARK_DIRTY);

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

    void setArtPathLineAlignment(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final ArtPathLineAlignment alignment) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathLineAlignment(identity, modelSource, model, ref, alignment);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        final ArtPathLineAlignment target = Objects.requireNonNull(alignment, "alignment");
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (Optional.of(target).equals(core.artPathLineAlignment(value.source()))) return;
        final Object nativeAlignment = core.resolveNativeLineAlignment(target);
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Line Alignment",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.art-path-source.set-line-alignment", value.source(), nativeAlignment),
                () -> Optional.of(target).equals(core.artPathLineAlignment(value.source())));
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

    void setArtPathColorComposition(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final ColorComposition composition) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathColorComposition(identity, modelSource, model, ref, composition);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        Objects.requireNonNull(composition, "composition");
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final Object hostValue =
                hostEnumValue("cubism.editor-model.color-composition.values", "Color composition", composition.name());
        final Object current = resolver.invoke("cubism.editor-model.art-path-source.color-composition", value.source());
        if (current == hostValue) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Color Composition",
                true,
                () -> resolver.invoke(
                        "cubism.editor-model.art-path-source.set-color-composition", value.source(), hostValue),
                () -> resolver.invoke("cubism.editor-model.art-path-source.color-composition", value.source())
                        == hostValue);
    }

    void setArtPathMultiplyColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Color color) {
        setArtPathFormColor(identity, modelSource, model, ref, color, true);
    }

    void setArtPathScreenColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Color color) {
        setArtPathFormColor(identity, modelSource, model, ref, color, false);
    }

    private void setArtPathFormColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Color color,
            final boolean multiply) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathFormColor(identity, modelSource, model, ref, color, multiply);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        Objects.requireNonNull(color, "color");
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final Object form = core.artPathForm(model, value.source());
        final String getterAlias = multiply
                ? "cubism.editor-model.drawable-form.multiply-color"
                : "cubism.editor-model.drawable-form.screen-color";
        final String setterAlias = multiply
                ? "cubism.editor-model.drawable-form.set-multiply-color"
                : "cubism.editor-model.drawable-form.set-screen-color";
        final String action = multiply ? "Turboism: Set ArtPath Multiply Color" : "Turboism: Set ArtPath Screen Color";
        final Color current = core.readColor(resolver.invoke(getterAlias, form));
        if (current.equals(color)) return;
        writeInspector(
                modelSource,
                value.source(),
                action,
                false,
                () -> {
                    final Object hostColor = resolver.construct(
                            "cubism.editor-model.float-color.create",
                            Float.valueOf(color.red()),
                            Float.valueOf(color.green()),
                            Float.valueOf(color.blue()),
                            Float.valueOf(color.alpha()));
                    resolver.invoke(setterAlias, form, hostColor);
                },
                () -> core.readColor(resolver.invoke(getterAlias, form)).equals(color));
    }

    void setArtPathUserData(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final String userData) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathUserData(identity, modelSource, model, ref, userData);
                return null;
            });
            return;
        }
        requireArtPathInspectorAuthorization();
        if (userData == null) {
            throw new IllegalArgumentException("userData must not be null");
        }
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (userData.equals(core.artPathUserData(value.source()))) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath User Data",
                true,
                () -> resolver.invoke("cubism.editor-model.art-path-source.set-user-data", value.source(), userData),
                () -> userData.equals(core.artPathUserData(value.source())));
    }

    ArtPathBrushPreset createArtPathBrush(
            final String identity, final Object modelSource, final Object model, final ArtPathBrushSpec spec) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism custom brush creation", () -> createArtPathBrush(identity, modelSource, model, spec));
        }
        requireArtPathBrushWriteAuthorization();
        Objects.requireNonNull(spec, "spec");
        final String name = spec.name()
                .orElseThrow(
                        () -> new IllegalArgumentException("ArtPathBrushSpec.name is required when creating a brush"));
        currentGuard.requireCurrent(identity, model);
        final Object setting = requireBrushSetting(modelSource);
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object nativeId = spec.id()
                .map(text -> resolver.construct("cubism.editor-model.art-path-brush-id.create", text))
                .orElse(null);
        final Object brush =
                resolver.construct("cubism.editor-model.art-path-brush.create", modelSource, name, nativeId);
        applyBrushSpec(modelSource, brush, spec, false);
        final ArtPathBrushPreset expected = core.readArtPathBrushPreset(brush, true);
        final String createdGuid = expected.guid();
        final AtomicReference<ArtPathBrushPreset> createdRef = new AtomicReference<>();
        final String action = "Turboism: Create ArtPath Brush";
        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-brush:create:" + createdGuid)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitBrushSettingUndo(edit, modelSource, setting, action, app))
                .mutate(() -> {
                    final List<?> existing = list(
                            resolver.invoke("cubism.editor-model.art-path-brush-setting.brushes", setting),
                            "Editor ArtPath brush catalog");
                    resolver.invoke(
                            "cubism.editor-model.art-path-brush-setting.add-brush",
                            setting,
                            brush,
                            Integer.valueOf(existing.size()));
                })
                .verifyApplied(() -> {
                    final Optional<ArtPathBrushPreset> found = findBrushPresetByGuid(modelSource, createdGuid);
                    if (found.isEmpty()) {
                        return false;
                    }
                    createdRef.set(found.orElseThrow());
                    return found.orElseThrow().equals(expected);
                })
                .refresh(INSPECTOR_REFRESH)
                .build());
        return createdRef.get();
    }

    ArtPathBrushPreset updateArtPathBrush(
            final String identity,
            final Object modelSource,
            final Object model,
            final String brushGuid,
            final ArtPathBrushSpec spec) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism custom brush update",
                    () -> updateArtPathBrush(identity, modelSource, model, brushGuid, spec));
        }
        requireArtPathBrushWriteAuthorization();
        final String targetGuid = requireNonBlankGuid(brushGuid);
        Objects.requireNonNull(spec, "spec");
        currentGuard.requireCurrent(identity, model);
        final Object setting = requireBrushSetting(modelSource);
        final Object brush = findNativeBrushByGuid(setting, targetGuid)
                .orElseThrow(() -> new NoSuchElementException("Cubism ArtPath brush is absent: " + targetGuid));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final AtomicReference<ArtPathBrushPreset> updatedRef = new AtomicReference<>();
        final String action = "Turboism: Update ArtPath Brush";
        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-brush:update:" + targetGuid)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitBrushSettingUndo(edit, modelSource, setting, action, app))
                .mutate(() -> applyBrushSpec(modelSource, brush, spec, true))
                .verifyApplied(() -> {
                    final Optional<ArtPathBrushPreset> found = findBrushPresetByGuid(modelSource, targetGuid);
                    if (found.isEmpty()) {
                        return false;
                    }
                    final ArtPathBrushPreset actual = found.orElseThrow();
                    if (spec.name().isPresent() && !spec.name().orElseThrow().equals(actual.name())) {
                        return false;
                    }
                    if (spec.id().isPresent() && !spec.id().equals(actual.id())) {
                        return false;
                    }
                    if (spec.drawingCurveType().isPresent()
                            && !spec.drawingCurveType().equals(actual.drawingCurveType())) {
                        return false;
                    }
                    if (spec.widthCoefficient().isPresent()
                            && Float.compare(spec.widthCoefficient().orElseThrow(), actual.widthCoefficient()) != 0) {
                        return false;
                    }
                    if (spec.textureUvData().isPresent()
                            && !spec.textureUvData().equals(actual.textureUvData())) {
                        return false;
                    }
                    if (spec.fixWidthData().isPresent() && !spec.fixWidthData().equals(actual.fixWidthData())) {
                        return false;
                    }
                    if (spec.clearTextureInput() && actual.textureInput().isPresent()) {
                        return false;
                    }
                    if (spec.textureInput().isPresent() && !spec.textureInput().equals(actual.textureInput())) {
                        return false;
                    }
                    if (spec.spriteData().isPresent() && !spec.spriteData().equals(actual.spriteData())) {
                        return false;
                    }
                    updatedRef.set(actual);
                    return true;
                })
                .refresh(INSPECTOR_REFRESH)
                .build());
        return updatedRef.get();
    }

    void removeArtPathBrush(
            final String identity, final Object modelSource, final Object model, final String brushGuid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism custom brush deletion", () -> {
                removeArtPathBrush(identity, modelSource, model, brushGuid);
                return null;
            });
            return;
        }
        requireArtPathBrushWriteAuthorization();
        final String targetGuid = requireNonBlankGuid(brushGuid);
        currentGuard.requireCurrent(identity, model);
        final Object setting = requireBrushSetting(modelSource);
        final Object brush = findNativeBrushByGuid(setting, targetGuid)
                .orElseThrow(() -> new NoSuchElementException("Cubism ArtPath brush is absent: " + targetGuid));
        for (final ArtPathRef ref : core.artPathRefs(identity, modelSource, model)) {
            if (core.artPathBrushGuid(ref.source()).filter(targetGuid::equals).isPresent()) {
                throw new IllegalStateException("Cannot remove ArtPath brush " + targetGuid + " because ArtPath "
                        + ref.id() + " references it.");
            }
        }
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final String action = "Turboism: Delete ArtPath Brush";
        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-brush:delete:" + targetGuid)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitBrushSettingUndo(edit, modelSource, setting, action, app))
                .mutate(() ->
                        resolver.invoke("cubism.editor-model.art-path-brush-setting.remove-brush", setting, brush))
                .verifyApplied(
                        () -> findBrushPresetByGuid(modelSource, targetGuid).isEmpty())
                .refresh(INSPECTOR_REFRESH)
                .build());
    }

    ArtPathDefaultBrushSetting setArtPathDefaultBrushSetting(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathDefaultBrushSetting setting) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism default brush write",
                    () -> setArtPathDefaultBrushSetting(identity, modelSource, model, setting));
        }
        requireArtPathDefaultBrushWriteAuthorization();
        final ArtPathDefaultBrushSetting target = Objects.requireNonNull(setting, "setting");
        currentGuard.requireCurrent(identity, model);
        final Object nativeSetting = core.resolveDefaultBrushSettingNative();
        final ArtPathDefaultBrushSetting before = core.readDefaultBrushSettingNative(nativeSetting);
        if (before.equals(target)) {
            return before;
        }
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final String action = "Turboism: Set ArtPath Default Brush Setting";
        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path:default-brush")
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> {
                    final Object undoFn = resolver.createFunctionalConstructorArgumentProxy(
                            "cubism.editor-model.lambda-undo.create", 2, ignored -> {
                                applyDefaultBrushSettingNative(nativeSetting, before);
                                return null;
                            });
                    final Object redoFn = resolver.createFunctionalConstructorArgumentProxy(
                            "cubism.editor-model.lambda-undo.create", 3, ignored -> {
                                applyDefaultBrushSettingNative(nativeSetting, target);
                                return null;
                            });
                    final Object undo = resolver.construct(
                            "cubism.editor-model.lambda-undo.create", action, nativeSetting, undoFn, redoFn, null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                            "Editor ArtPath Default Brush");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                final Object pack =
                                        resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
                                if (pack != null) {
                                    resolver.invoke("cubism.editor-model.complete-pack.update-inspector", pack);
                                    resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", pack);
                                }
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                })
                .mutate(() -> applyDefaultBrushSettingNative(nativeSetting, target))
                .verifyApplied(() -> target.equals(core.readDefaultBrushSettingNative(nativeSetting)))
                .refresh(DEFAULT_BRUSH_REFRESH)
                .build());
        return core.readDefaultBrushSettingNative(nativeSetting);
    }

    private void requireArtPathDefaultBrushWriteAuthorization() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                        EditorArtPathDefaultBrushSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath default brush writes require exact verified Cubism 5.0+ host evidence.");
        }
    }

    private void applyDefaultBrushSettingNative(final Object nativeSetting, final ArtPathDefaultBrushSetting target) {
        resolver.invoke(
                "cubism.editor-model.art-path-default-brush-setting.set-width",
                nativeSetting,
                Float.valueOf(target.width()));
        resolver.invoke(
                "cubism.editor-model.art-path-default-brush-setting.set-opacity",
                nativeSetting,
                Float.valueOf(target.opacity()));
        final Color c = target.color();
        final Object hostColor = resolver.construct(
                "cubism.editor-model.color.create",
                Float.valueOf(c.red()),
                Float.valueOf(c.green()),
                Float.valueOf(c.blue()),
                Float.valueOf(c.alpha()));
        resolver.invoke("cubism.editor-model.art-path-default-brush-setting.set-color", nativeSetting, hostColor);
        final Object hostGuid = target.brushGuid()
                .map(guid -> resolver.construct("cubism.editor-model.art-path-brush-guid.create", guid))
                .orElse(null);
        resolver.invoke("cubism.editor-model.art-path-default-brush-setting.set-brush-guid", nativeSetting, hostGuid);
    }

    private void admitBrushSettingUndo(
            final Object edit, final Object modelSource, final Object setting, final String action, final Object app) {
        final Object undo = resolver.construct("cubism.editor-model.simple-undo.create", action, setting, null);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE), "Editor ArtPath Brush");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
    }

    private Object requireBrushSetting(final Object modelSource) {
        final Object setting =
                resolver.invoke("cubism.editor-model.model-source.art-path-brushes-setting", modelSource);
        if (setting == null || !resolver.isInstance("cubism.editor-model.art-path-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath brush setting is unavailable.");
        }
        return setting;
    }

    private Optional<Object> findNativeBrushByGuid(final Object setting, final String brushGuid) {
        final Object rawBrushes = resolver.invoke("cubism.editor-model.art-path-brush-setting.brushes", setting);
        if (rawBrushes == null) {
            return Optional.empty();
        }
        for (final Object brush : list(rawBrushes, "Editor ArtPath brush catalog")) {
            final Object guidObj = resolver.invoke("cubism.editor-model.art-path-brush.guid", brush);
            if (guidObj != null) {
                final String value =
                        string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "Editor ArtPath brush GUID");
                if (brushGuid.equals(value)) {
                    return Optional.of(brush);
                }
            }
        }
        return Optional.empty();
    }

    private Optional<ArtPathBrushPreset> findBrushPresetByGuid(final Object modelSource, final String brushGuid) {
        return core.artPathBrushes(modelSource).stream()
                .filter(preset -> brushGuid.equals(preset.guid()))
                .findFirst();
    }

    private void applyBrushSpec(
            final Object modelSource, final Object brush, final ArtPathBrushSpec spec, final boolean applyIdentity) {
        if (applyIdentity) {
            spec.name().ifPresent(name -> resolver.invoke("cubism.editor-model.art-path-brush.set-name", brush, name));
            spec.id().ifPresent(id -> {
                final Object nativeId = resolver.construct("cubism.editor-model.art-path-brush-id.create", id);
                resolver.invoke("cubism.editor-model.art-path-brush.set-id", brush, nativeId);
            });
        }
        spec.drawingCurveType().ifPresent(curveType -> {
            final Object hostCurve = hostEnumValue(
                    "cubism.editor-model.art-path-drawing-curve-type.values", "ArtPath drawing curve type", curveType);
            resolver.invoke("cubism.editor-model.art-path-brush.set-drawing-curve-type", brush, hostCurve);
        });
        spec.widthCoefficient()
                .ifPresent(width -> resolver.invoke(
                        "cubism.editor-model.art-path-brush.set-width-coefficient", brush, Float.valueOf(width)));
        spec.textureUvData().ifPresent(uv -> applyBrushTextureUvData(brush, uv));
        spec.fixWidthData().ifPresent(fw -> applyBrushFixWidthData(brush, fw));
        if (spec.clearTextureInput()) {
            clearBrushTextureInput(brush);
        } else if (spec.textureInput().isPresent()) {
            applyBrushTextureInput(modelSource, brush, spec.textureInput().orElseThrow());
        }
        spec.spriteData().ifPresent(spriteData -> applyBrushSpriteData(brush, spriteData));
    }

    private void applyBrushSpriteData(final Object brush, final ArtPathBrushPreset.SpriteData spriteData) {
        Object nativeSprite = resolver.invoke("cubism.editor-model.art-path-brush.sprite-data", brush);
        if (nativeSprite == null) {
            nativeSprite = resolver.construct("cubism.editor-model.art-path-sprite-data.create");
            resolver.invoke("cubism.editor-model.art-path-brush.set-sprite-data", brush, nativeSprite);
        }
        if (nativeSprite == null
                || !resolver.isInstance("cubism.editor-model.art-path-sprite-data.class", nativeSprite)) {
            throw unavailable("Editor ArtPath brush SpriteData is unavailable.");
        }
        resolver.invoke(
                "cubism.editor-model.art-path-sprite-data.set-density",
                nativeSprite,
                Float.valueOf(spriteData.density()));
        final int[] atlasSize = new int[spriteData.atlasSizeInfo().size()];
        for (int index = 0; index < atlasSize.length; index++) {
            atlasSize[index] = spriteData.atlasSizeInfo().get(index);
        }
        resolver.invoke("cubism.editor-model.art-path-sprite-data.set-atlas-size-info", nativeSprite, atlasSize);
        final float[] atlasUv = new float[spriteData.atlasUvInfo().size()];
        for (int index = 0; index < atlasUv.length; index++) {
            atlasUv[index] = spriteData.atlasUvInfo().get(index);
        }
        resolver.invoke("cubism.editor-model.art-path-sprite-data.set-atlas-uv-info", nativeSprite, atlasUv);
        resolver.invoke(
                "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification",
                nativeSprite,
                Float.valueOf(spriteData.useTextureMagnification()));
    }

    private void applyBrushTextureUvData(final Object brush, final ArtPathBrushPreset.TextureUvData uv) {
        final Object nativeUv = resolver.invoke("cubism.editor-model.art-path-brush.texture-uv-data", brush);
        if (nativeUv == null || !resolver.isInstance("cubism.editor-model.art-path-texture-uv-data.class", nativeUv)) {
            throw unavailable("Editor ArtPath brush TextureUvData is unavailable.");
        }
        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.set-up", nativeUv, Float.valueOf(uv.up()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-up-inter", nativeUv, Float.valueOf(uv.upInter()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-center", nativeUv, Float.valueOf(uv.center()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-down-inter", nativeUv, Float.valueOf(uv.downInter()));
        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.set-down", nativeUv, Float.valueOf(uv.down()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-in-start", nativeUv, Float.valueOf(uv.inStart()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-start",
                nativeUv,
                Float.valueOf(uv.repeatStart()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-end", nativeUv, Float.valueOf(uv.repeatEnd()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-out-end", nativeUv, Float.valueOf(uv.outEnd()));
    }

    private void applyBrushFixWidthData(final Object brush, final ArtPathBrushPreset.FixWidthData fw) {
        final Object nativeFw = resolver.invoke("cubism.editor-model.art-path-brush.fix-width-data", brush);
        if (nativeFw == null || !resolver.isInstance("cubism.editor-model.art-path-fix-width-data.class", nativeFw)) {
            throw unavailable("Editor ArtPath brush FixWidthData is unavailable.");
        }
        resolver.invoke(
                "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width",
                nativeFw,
                Float.valueOf(fw.upFixedWidth()));
        resolver.invoke(
                "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width",
                nativeFw,
                Float.valueOf(fw.downFixedWidth()));
    }

    private void clearBrushTextureInput(final Object brush) {
        final Object current = resolver.invoke("cubism.editor-model.art-path-brush.current-texture-input", brush);
        resolver.invoke("cubism.editor-model.art-path-brush.set-current-texture-input", brush, new Object[] {null});
        if (current != null) {
            resolver.invoke("cubism.editor-model.art-path-brush.remove-texture-input", brush, current);
        }
    }

    private void applyBrushTextureInput(
            final Object modelSource, final Object brush, final ArtPathBrushPreset.TextureInput input) {
        final Object textureManager = resolver.invoke("cubism.editor-model.model-source.texture-manager", modelSource);
        if (textureManager == null) {
            throw unavailable("Editor texture manager is unavailable.");
        }
        final Object nativeInput;
        if (ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE.equals(input.kind())) {
            final Object rawImages =
                    resolver.invoke("cubism.editor-model.texture-manager.all-model-images", textureManager);
            Object foundImage = null;
            for (final Object image : list(rawImages, "Editor model images")) {
                final Object guidObj = resolver.invoke("cubism.editor-model.model-image.guid", image);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(
                                        resolver.invoke("cubism.editor-model.guid.value", guidObj),
                                        "ModelImage GUID"))) {
                    foundImage = image;
                    break;
                }
            }
            if (foundImage == null) {
                throw new NoSuchElementException("Model image is absent: " + input.resourceGuid());
            }
            nativeInput = resolver.construct("cubism.editor-model.texture-input-model-image.create", brush, foundImage);
        } else {
            final Object rawAtlases =
                    resolver.invoke("cubism.editor-model.texture-manager.texture-atlases", textureManager);
            Object foundAtlas = null;
            for (final Object atlas : list(rawAtlases, "Editor texture atlases")) {
                final Object guidObj = resolver.invoke("cubism.editor-model.texture-atlas.guid", atlas);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(
                                        resolver.invoke("cubism.editor-model.guid.value", guidObj),
                                        "TextureAtlas GUID"))) {
                    foundAtlas = atlas;
                    break;
                }
            }
            if (foundAtlas == null) {
                throw new NoSuchElementException("Texture atlas is absent: " + input.resourceGuid());
            }
            nativeInput = resolver.construct(
                    "cubism.editor-model.texture-input-texture-atlas-region.create", brush, foundAtlas);
        }
        resolver.invoke("cubism.editor-model.art-path-brush.add-texture-input", brush, nativeInput);
        resolver.invoke("cubism.editor-model.art-path-brush.set-current-texture-input", brush, nativeInput);
    }

    private Object hostEnumValue(final String valuesAlias, final String label, final String name) {
        final Object values = resolver.invokeStatic(valuesAlias);
        if (!(values instanceof Object[] hostValues)) {
            throw unavailable("Editor " + label + " host values are unavailable.");
        }
        for (final Object hostValue : hostValues) {
            if (hostValue instanceof Enum<?> mode && name.equals(mode.name())) {
                return hostValue;
            }
        }
        throw new IllegalArgumentException(label + " " + name + " is not supported by this Cubism host.");
    }

    private void requireArtPathBrushWriteAuthorization() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw unavailable("Exact-version ArtPath custom brush editing is unavailable.");
        }
    }

    private static String requireNonBlankGuid(final String brushGuid) {
        final String trimmed = Objects.requireNonNull(brushGuid, "brushGuid").trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("brushGuid must not be blank");
        }
        return trimmed;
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
                    "Editor ArtPath Inspector writes require exact verified Cubism 5.0+ host evidence.");
        }
    }

    private void requireArtPathAuthoringAuthorization() {
        requireArtPathInspectorAuthorization();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath authoring writes require exact verified Cubism 5.0+ host evidence.");
        }
    }
}
