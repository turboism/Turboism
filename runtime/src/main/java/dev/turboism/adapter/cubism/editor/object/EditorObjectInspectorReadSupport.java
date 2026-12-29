package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only inspector snapshot projection and validation helpers for {@link EditorObjectInspectorAccess}. */
abstract class EditorObjectInspectorReadSupport extends EditorObjectInspectorHostSupport {
    /**
     * Ref.
     *
     * @param ref the ref
     * @return the glue name
     */
    public String glueName(final GlueRef ref) {
        final Object value = rawGlueName(ref.source());
        if (value == null) return ref.id();
        final String name = (String) value;
        return name.isBlank() ? ref.id() : name;
    }

    Object rawGlueName(final Object source) {
        final Object value = handles().invoke("cubism.editor-model.glue-source.local-name", source);
        if (value != null && !(value instanceof String)) {
            throw unavailable("Editor Glue name is invalid.");
        }
        return value;
    }

    void setGlueIdValue(final Object source, final String id) {
        final Object hostId = handles().construct("cubism.editor-model.glue-id.create", id);
        handles().invoke("cubism.editor-model.glue-source.set-id", source, hostId);
    }

    /**
     * Set art path locked.
     *
     * @param identity the identity
     * @param ref the ref
     * @param locked the locked
     * @param modelSource the model source
     * @param model the model
     */
    public void setArtPathLocked(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.parameter-controllable-source.set-locked",
                                value.source(),
                                Boolean.valueOf(locked)),
                () -> core.sourceFlag(
                                "cubism.editor-model.parameter-controllable-source.locked",
                                value.source(),
                                "ArtPath lock state")
                        == locked);
    }

    /**
     * Set art path opacity.
     *
     * @param modelSource the model source
     * @param model the model
     * @param identity the identity
     * @param opacity the opacity
     * @param ref the ref
     */
    public void setArtPathOpacity(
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
                number(handles().invoke("cubism.editor-model.drawable-form.opacity", form), "ArtPath opacity");
        if (Float.compare(current, opacity) == 0) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Opacity",
                false,
                () -> handles().invoke("cubism.editor-model.drawable-form.set-opacity", form, Float.valueOf(opacity)),
                () -> Float.compare(
                                number(
                                        handles().invoke("cubism.editor-model.drawable-form.opacity", form),
                                        "ArtPath opacity"),
                                opacity)
                        == 0);
    }

    /**
     * Set art path draw order.
     *
     * @param drawOrder the draw order
     * @param identity the identity
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     */
    public void setArtPathDrawOrder(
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
                integer(handles().invoke("cubism.editor-model.drawable-form.draw-order", form), "ArtPath draw order");
        if (current == drawOrder) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Draw Order",
                false,
                () -> handles()
                        .invoke("cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(drawOrder)),
                () -> integer(
                                handles().invoke("cubism.editor-model.drawable-form.draw-order", form),
                                "ArtPath draw order")
                        == drawOrder);
    }

    /**
     * Set art path control points.
     *
     * @param identity the identity
     * @param ref the ref
     * @param controlPoints the control points
     * @param modelSource the model source
     * @param model the model
     */
    public void setArtPathControlPoints(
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
        final Object drawableGuid = handles().invoke("cubism.editor-model.art-mesh-source.guid", value.source());
        final Object nativePoints = handles().construct("cubism.editor-model.c-array-list.create");
        for (ArtPathPoint point : requested) {
            handles()
                    .invoke(
                            "cubism.editor-model.c-array-list.add",
                            nativePoints,
                            core.buildNativeArtPathPoint(drawableGuid, point));
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Control Points",
                false,
                () -> handles().invoke("cubism.editor-model.art-path-form.set-positions", form, nativePoints),
                () -> handles().invoke("cubism.editor-model.art-path-form.positions", form) instanceof List<?> readBack
                        && readBack.size() == requested.size());
    }

    /**
     * Set art path brush guid.
     *
     * @param brushGuid the brush guid
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param identity the identity
     */
    public void setArtPathBrushGuid(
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
                .map(text -> handles().construct("cubism.editor-model.art-path-brush-guid.create", text))
                .orElse(null);
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Brush",
                true,
                () -> handles()
                        .invoke("cubism.editor-model.art-path-source.set-brush-guid", value.source(), nativeGuid),
                () -> normalized.equals(core.artPathBrushGuid(value.source())));
    }

    /**
     * Set art path curve type.
     *
     * @param identity the identity
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param curveType the curve type
     */
    public void setArtPathCurveType(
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
                () -> handles()
                        .invoke("cubism.editor-model.art-path-source.set-line-algorithm", value.source(), algorithm),
                () -> Optional.ofNullable(resolvedName).equals(core.artPathCurveType(value.source())));
    }

    /**
     * Set art path closed.
     *
     * @param identity the identity
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param closed the closed
     */
    public void setArtPathClosed(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.art-path-source.set-closed",
                                value.source(),
                                Boolean.valueOf(closed)),
                () -> core.artPathClosed(model, value.source()) == closed);
    }

    /**
     * Set art path line alignment.
     *
     * @param modelSource the model source
     * @param model the model
     * @param identity the identity
     * @param alignment the alignment
     * @param ref the ref
     */
    public void setArtPathLineAlignment(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.art-path-source.set-line-alignment",
                                value.source(),
                                nativeAlignment),
                () -> Optional.of(target).equals(core.artPathLineAlignment(value.source())));
    }

    /**
     * Sets the ArtPath curve subdivision count ({@code divNum}).
     *
     * @param identity the model identity
     * @param modelSource the host model source
     * @param model the host model instance
     * @param ref the ArtPath reference
     * @param divNum the subdivision count in {@code [1, 200]}
     */
    public void setArtPathDivNum(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final int divNum) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism inspector write", () -> {
                setArtPathDivNum(identity, modelSource, model, ref, divNum);
                return null;
            });
            return;
        }
        requireArtPathAuthoringAuthorization();
        if (divNum < 1 || divNum > 200) {
            throw new IllegalArgumentException("divNum must be in [1, 200], got: " + divNum);
        }
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        if (core.artPathDivNum(value.source()) == divNum) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath DivNum",
                true,
                () -> handles().artPathSourceSetDivNum().invoke(value.source(), Integer.valueOf(divNum)),
                () -> core.artPathDivNum(value.source()) == divNum);
    }

    /**
     * Set art path clipping mask ids.
     *
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param maskIds the mask ids
     * @param identity the identity
     */
    public void setArtPathClippingMaskIds(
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
        final Object nativeList = handles().construct("cubism.editor-model.c-array-list.create");
        for (ArtMeshId maskId : requested) {
            final Object maskSource =
                    drawablesById.get(Objects.requireNonNull(maskId, "maskId").value());
            if (maskSource == null) {
                throw new IllegalArgumentException(
                        "Cubism ArtMesh clipping mask is absent from the active model: " + maskId.value());
            }
            handles()
                    .invoke(
                            "cubism.editor-model.c-array-list.add",
                            nativeList,
                            handles().invoke("cubism.editor-model.art-mesh-source.guid", maskSource));
        }
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Clipping Masks",
                true,
                () -> handles()
                        .invoke("cubism.editor-model.art-mesh-source.set-clip-guid-list", value.source(), nativeList),
                () -> requested.equals(core.artPathClippingMaskIds(identity, modelSource, model, value.source())));
    }

    /**
     * Set art path invert clipping mask.
     *
     * @param identity the identity
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param inverted the inverted
     */
    public void setArtPathInvertClippingMask(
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
                () -> handles()
                        .invoke(
                                "cubism.editor-model.art-mesh-source.set-inverted-mask",
                                value.source(),
                                Boolean.valueOf(inverted)),
                () -> core.artPathInvertClippingMask(value.source()) == inverted);
    }

    /**
     * Set art path color composition.
     *
     * @param modelSource the model source
     * @param model the model
     * @param composition the composition
     * @param identity the identity
     * @param ref the ref
     */
    public void setArtPathColorComposition(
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
        final ColorComposition requested = EditorCompositionCodec.requireWritableColorComposition(composition);
        final ArtPathRef value = core.currentArtPath(identity, modelSource, model, ref);
        final Object hostValue =
                hostEnumValue("cubism.editor-model.color-composition.values", "Color composition", requested.name());
        final Object current =
                handles().invoke("cubism.editor-model.art-path-source.color-composition", value.source());
        if (current == hostValue) return;
        writeInspector(
                modelSource,
                value.source(),
                "Turboism: Set ArtPath Color Composition",
                true,
                () -> handles()
                        .invoke("cubism.editor-model.art-path-source.set-color-composition", value.source(), hostValue),
                () -> handles().invoke("cubism.editor-model.art-path-source.color-composition", value.source())
                        == hostValue);
    }

    /**
     * Set art path multiply color.
     *
     * @param modelSource the model source
     * @param model the model
     * @param color the color
     * @param identity the identity
     * @param ref the ref
     */
    public void setArtPathMultiplyColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Color color) {
        setArtPathFormColor(identity, modelSource, model, ref, color, true);
    }

    /**
     * Set art path screen color.
     *
     * @param ref the ref
     * @param modelSource the model source
     * @param model the model
     * @param color the color
     * @param identity the identity
     */
    public void setArtPathScreenColor(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final Color color) {
        setArtPathFormColor(identity, modelSource, model, ref, color, false);
    }

    void setArtPathFormColor(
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
        final Color current = core.readColor(handles().invoke(getterAlias, form));
        if (current.equals(color)) return;
        writeInspector(
                modelSource,
                value.source(),
                action,
                false,
                () -> {
                    final Object hostColor = handles()
                            .construct(
                                    "cubism.editor-model.float-color.create",
                                    Float.valueOf(color.red()),
                                    Float.valueOf(color.green()),
                                    Float.valueOf(color.blue()),
                                    Float.valueOf(color.alpha()));
                    handles().invoke(setterAlias, form, hostColor);
                },
                () -> core.readColor(handles().invoke(getterAlias, form)).equals(color));
    }

    /**
     * Set art path user data.
     *
     * @param ref the ref
     * @param userData the user data
     * @param modelSource the model source
     * @param model the model
     * @param identity the identity
     */
    public void setArtPathUserData(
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
                () -> handles().invoke("cubism.editor-model.art-path-source.set-user-data", value.source(), userData),
                () -> userData.equals(core.artPathUserData(value.source())));
    }
}
