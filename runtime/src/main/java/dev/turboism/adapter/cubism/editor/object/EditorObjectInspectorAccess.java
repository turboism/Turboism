package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact-version Inspector writes for Deformer and Glue editor objects. */
public final class EditorObjectInspectorAccess extends EditorObjectInspectorReadSupport implements AutoCloseable {

    static final String OPERATION_ID = "cubism.object.inspector-write";

    /**
     * Creates a new editor object inspector access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param core core
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     * @param authoringWriter authoring writer
     */
    public EditorObjectInspectorAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter) {
        this(
                resolver,
                currentGuard,
                core,
                hierarchyEditAccess,
                authoringCoordinator,
                authoringBinding,
                authoringWriter,
                null);
    }

    /**
     * Creates a new editor object inspector access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param core core
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     * @param authoringWriter authoring writer
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorObjectInspectorAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectCallSites sharedCallSites) {
        this.resolver = resolver;
        this.currentGuard = currentGuard;
        this.core = core;
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        this.authoringWriter = authoringWriter;
        if (sharedCallSites != null) {
            this.callSites = sharedCallSites;
            this.ownsCallSites = false;
        }
    }

    // ===== Editor Inspector family writes: Deformer and Glue =====

    /**
     * Performs set deformer name on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param name name
     */
    public void setDeformerName(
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
                () -> handles().invoke("cubism.editor-model.deformer-source.set-local-name", value.source(), requested),
                () -> requested.equals(core.objectName(value.source(), value.id())));
    }

    /**
     * Performs set deformer id on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param id id
     */
    public void setDeformerId(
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
                    final Object hostId = handles().construct("cubism.editor-model.deformer-id.create", newId);
                    handles().invoke("cubism.editor-model.deformer-source.set-id", value.source(), hostId);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())));
    }

    /**
     * Performs set deformer target on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param target target
     */
    public void setDeformerTarget(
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
            targetGuid = handles().invoke("cubism.editor-model.deformer-source.guid", targetSource);
        }
        final Object currentGuid = handles().invoke("cubism.editor-model.deformer-source.guid", value.source());
        if (currentGuid == targetGuid) return;
        if (targetSource != null && hierarchyEditAccess != null && hierarchyEditAccess.relationCaptureAvailable()) {
            hierarchyEditAccess.setParent(
                    identity, modelSource, model, value.source(), targetSource, true, -1, "Deformer");
            return;
        }
        changeDeformerTarget(modelSource, model, value.source(), targetSource, targetGuid);
    }

    /**
     * Performs set deformer multiply color on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param color color
     */
    public void setDeformerMultiplyColor(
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

    /**
     * Performs set deformer screen color on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param color color
     */
    public void setDeformerScreenColor(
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

    /**
     * Performs set glue name on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param name name
     */
    public void setGlueName(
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
                    handles().invoke("cubism.editor-model.glue-source.set-local-name", value.source(), requested);
                    verifyModel(modelSource);
                },
                () -> requested.equals(rawGlueName(value.source())),
                () -> {
                    handles().invoke("cubism.editor-model.glue-source.set-local-name", value.source(), original);
                    verifyModel(modelSource);
                },
                () -> Objects.equals(original, rawGlueName(value.source())));
    }

    /**
     * Performs set glue id on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param id id
     */
    public void setGlueId(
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
                    handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())),
                () -> {
                    setGlueIdValue(value.source(), original);
                    handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> original.equals(core.objectId(value.source())));
    }

    /**
     * Performs set glue intensity on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param intensity intensity
     */
    public void setGlueIntensity(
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
                number(handles().invoke("cubism.editor-model.glue-form.intensity", form), "Glue intensity");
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
                () -> handles().invoke("cubism.editor-model.glue-form.set-intensity", form, Float.valueOf(intensity)),
                () -> Float.compare(
                                number(
                                        handles().invoke("cubism.editor-model.glue-form.intensity", form),
                                        "Glue intensity"),
                                intensity)
                        == 0,
                () -> handles().invoke("cubism.editor-model.glue-form.set-intensity", form, Float.valueOf(original)),
                () -> Float.compare(
                                number(
                                        handles().invoke("cubism.editor-model.glue-form.intensity", form),
                                        "Glue intensity"),
                                original)
                        == 0);
    }

    /**
     * Performs set glue drawable a on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param id id
     */
    public void setGlueDrawableA(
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

    /**
     * Performs set glue drawable b on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param id id
     */
    public void setGlueDrawableB(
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

    /**
     * Performs glue intensity on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @return glue intensity result
     */
    public float glueIntensity(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        return number(
                handles()
                        .invoke(
                                "cubism.editor-model.glue-form.intensity",
                                glueForm(identity, modelSource, model, value)),
                "Glue intensity");
    }

    /**
     * Performs glue vertex bindings on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @return glue vertex bindings result
     */
    public List<GlueVertexBinding> glueVertexBindings(
            final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism Glue vertex bindings read", () -> glueVertexBindings(identity, modelSource, model, ref));
        }
        final GlueRef value = core.currentGlue(identity, modelSource, model, ref);
        return new EditorGlueVertexBindingCodec(resolver).read(value.source());
    }

    /**
     * Performs set glue vertex bindings on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param bindings bindings
     */
    public void setGlueVertexBindings(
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
                handles().invoke("cubism.editor-model.glue-source.target-art-mesh-a", value.source());
        final Object drawableBSource =
                handles().invoke("cubism.editor-model.glue-source.target-art-mesh-b", value.source());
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
                    handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                },
                () -> codec.matchesRaw(value.source(), desired),
                () -> {
                    codec.writeRaw(value.source(), original);
                    handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                },
                () -> codec.matchesRaw(value.source(), original)
                        && (beforeSnapshot == null
                                || snapshotReader
                                        .read(new GlueId(value.id()), value.source())
                                        .equals(beforeSnapshot)));
    }

    void setDeformerColor(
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
        final Object hostColor = handles()
                .invoke(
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
                    handles()
                            .invoke(
                                    "cubism.editor-model.float-color.set-red",
                                    hostColor,
                                    Float.valueOf(requested.red()));
                    handles()
                            .invoke(
                                    "cubism.editor-model.float-color.set-green",
                                    hostColor,
                                    Float.valueOf(requested.green()));
                    handles()
                            .invoke(
                                    "cubism.editor-model.float-color.set-blue",
                                    hostColor,
                                    Float.valueOf(requested.blue()));
                    handles()
                            .invoke(
                                    "cubism.editor-model.float-color.set-alpha",
                                    hostColor,
                                    Float.valueOf(requested.alpha()));
                },
                () -> sameColor(hostColor, requested));
    }

    void setGlueDrawable(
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
        final Object current = handles()
                .invoke(
                        targetA
                                ? "cubism.editor-model.glue-source.target-art-mesh-a"
                                : "cubism.editor-model.glue-source.target-art-mesh-b",
                        value.source());
        if (current == targetSource) return;
        final Object targetGuid = handles().invoke("cubism.editor-model.art-mesh-source.guid", targetSource);
        final Object originalGuid = handles().invoke("cubism.editor-model.art-mesh-source.guid", current);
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
                () -> handles().invoke(writeAlias, value.source(), targetGuid),
                () -> handles().invoke(readAlias, value.source()) == targetSource,
                () -> handles().invoke(writeAlias, value.source(), originalGuid),
                () -> handles().invoke(readAlias, value.source()) == current);
    }

    void writeGlueContribution(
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

    void admitGlueUndo(
            final Object edit, final Object modelSource, final Object objectSource, final String transactionLabel) {
        final Object handler =
                handles().invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        if (!handles().isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo = handles()
                .invoke(
                        "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                        handler,
                        transactionLabel);
        final Object accepted = handles().invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the Editor Glue Undo entry.");
        }
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        handles().invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    /**
     * Performs set art path name on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param name name
     */
    public void setArtPathName(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.parameter-controllable-source.set-local-name",
                                value.source(),
                                requested),
                () -> requested.equals(core.objectName(value.source(), value.id())));
    }

    /**
     * Performs set art path id on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param id id
     */
    public void setArtPathId(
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
                    final Object hostId = handles().construct("cubism.editor-model.drawable-id.create", newId);
                    handles().invoke("cubism.editor-model.drawable-source.set-id", value.source(), hostId);
                    handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    verifyModel(modelSource);
                },
                () -> newId.equals(core.objectId(value.source())));
    }

    /**
     * Performs set art path visible on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param visible visible
     */
    public void setArtPathVisible(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.parameter-controllable-source.set-visible",
                                value.source(),
                                Boolean.valueOf(visible)),
                () -> core.sourceFlag(
                                "cubism.editor-model.parameter-controllable-source.visible",
                                value.source(),
                                "ArtPath visibility")
                        == visible);
    }

    private void changeDeformerTarget(
            final Object modelSource,
            final Object model,
            final Object deformerSource,
            final Object targetSource,
            final Object targetGuid) {
        EditorHostThread.requireHostThread("Cubism inspector write");
        core.invalidateReadSnapshot();
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of("cubism.deformer.change-target", CHANGE_TARGET_ACTION)
                .subject("deformer:" + core.objectId(deformerSource) + ":target")
                .refusalLabel("Deformer.setTarget")
                .admit((edit, transactionLabel) -> {
                    final Object handler = handles()
                            .invoke("cubism.editor-model.parameter-controllable-source.handler", deformerSource);
                    if (!handles().isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
                        throw unavailable("Editor Deformer Undo handler is unavailable.");
                    }
                    // Construct-and-redo: the factory applies the retarget and returns the Undo.
                    final Object changeUndo = handles()
                            .invoke(
                                    "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                    handler,
                                    model,
                                    targetGuid,
                                    Boolean.FALSE);
                    EditorAuthoringWrite.requireUndoAccepted(
                            handles().invoke("cubism.editor-model.undo.add", edit, changeUndo, Boolean.TRUE),
                            "Deformer target");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                handles().invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                refreshBoth(app);
                                return null;
                            });
                    handles().invoke("cubism.editor-model.undo.add-listener", changeUndo, listener);
                })
                .mutate(() -> {})
                .verifyApplied(() -> handles()
                                .invoke(
                                        "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                        deformerSource)
                        == targetSource)
                .refresh(INSPECTOR_REFRESH)
                .build());
    }

    @Override
    void writeInspector(
            final Object modelSource,
            final Object objectSource,
            final String action,
            final boolean artPathBasicSettings,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism inspector write");
        core.invalidateReadSnapshot();
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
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

    /**
     * Performs set art path default brush setting on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param setting setting
     * @return set art path default brush setting result
     */
    public ArtPathDefaultBrushSetting setArtPathDefaultBrushSetting(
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
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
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
                    final Object undo = handles()
                            .construct(
                                    "cubism.editor-model.lambda-undo.create",
                                    action,
                                    nativeSetting,
                                    undoFn,
                                    redoFn,
                                    null);
                    EditorAuthoringWrite.requireUndoAccepted(
                            handles().invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE),
                            "Editor ArtPath Default Brush");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                final Object pack =
                                        handles().invoke("cubism.editor-model.app-controller.complete-pack", app);
                                if (pack != null) {
                                    handles().invoke("cubism.editor-model.complete-pack.update-inspector", pack);
                                    handles().invoke("cubism.editor-model.complete-pack.repaint-canvas", pack);
                                }
                                return null;
                            });
                    handles().invoke("cubism.editor-model.undo.add-listener", undo, listener);
                })
                .mutate(() -> applyDefaultBrushSettingNative(nativeSetting, target))
                .verifyApplied(() -> target.equals(core.readDefaultBrushSettingNative(nativeSetting)))
                .refresh(DEFAULT_BRUSH_REFRESH)
                .build());
        return core.readDefaultBrushSettingNative(nativeSetting);
    }

    /**
     * Performs remove art path brush on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param brushGuid brush guid
     */
    public void removeArtPathBrush(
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
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
        final String action = "Turboism: Delete ArtPath Brush";
        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-brush:delete:" + targetGuid)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitBrushSettingUndo(edit, modelSource, setting, action, app))
                .mutate(() ->
                        handles().invoke("cubism.editor-model.art-path-brush-setting.remove-brush", setting, brush))
                .verifyApplied(
                        () -> findBrushPresetByGuid(modelSource, targetGuid).isEmpty())
                .refresh(INSPECTOR_REFRESH)
                .build());
    }

    /**
     * Performs update art path brush on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param brushGuid brush guid
     * @param spec spec
     * @return update art path brush result
     */
    public ArtPathBrushPreset updateArtPathBrush(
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
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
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

    /**
     * Performs create art path brush on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     * @return create art path brush result
     */
    public ArtPathBrushPreset createArtPathBrush(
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
        final Object app = handles().invokeStatic("cubism.editor-model.app-controller.instance");
        final Object nativeId = spec.id()
                .map(text -> handles().construct("cubism.editor-model.art-path-brush-id.create", text))
                .orElse(null);
        final Object brush =
                handles().construct("cubism.editor-model.art-path-brush.create", modelSource, name, nativeId);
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
                            handles().invoke("cubism.editor-model.art-path-brush-setting.brushes", setting),
                            "Editor ArtPath brush catalog");
                    handles()
                            .invoke(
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

    /**
     * Releases all prebound inspector call-site handles owned by this access facade.
     */
    @Override
    public void close() {
        closeCallSites();
    }
}
