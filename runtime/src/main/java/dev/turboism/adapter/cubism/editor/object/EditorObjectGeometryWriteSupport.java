package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.history.decoder.ArtMeshPropertyCapture;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.mesh.NativeArtMeshTopologyWrite;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Vertex, mesh, warp-form, and Bezier geometry write helpers for {@link EditorObjectWriteAccess}. */
abstract class EditorObjectGeometryWriteSupport extends EditorObjectPropertyWriteSupport {

    /**
     * Preset.
     *
     * @param value the value
     * @param modelSource the model source
     * @param preset the preset
     * @return the auto generate art mesh
     */
    public boolean autoGenerateArtMesh(final Object modelSource, final ObjectRef value, final String preset) {
        return autoGenerateArtMesh(
                modelSource, value, dev.turboism.sdk.cubism.model.NativeAutoMeshOptions.forPreset(preset));
    }

    static float[] scaleXY(
            final float[] points,
            final float scaleX,
            final float scaleY,
            final dev.turboism.sdk.cubism.model.Point2 anchor) {
        final float[] result = new float[points.length];
        final float ax = anchor.x();
        final float ay = anchor.y();
        for (int i = 0; i + 1 < points.length; i += 2) {
            result[i] = ax + (points[i] - ax) * scaleX;
            result[i + 1] = ay + (points[i + 1] - ay) * scaleY;
        }
        return result;
    }

    /**
     * Value.
     *
     * @param modelSource the model source
     * @param value the value
     * @return the fit art mesh contour
     */
    public boolean fitArtMeshContour(final Object modelSource, final ObjectRef value) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch("Cubism fit ArtMesh contour", () -> fitArtMeshContour(modelSource, value));
        }
        requireWriteAuthorized(Kind.ART_MESH);
        final boolean[] updated = new boolean[1];
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Fit ArtMesh contour",
                () -> {
                    updated[0] = NativeArtMeshTopologyWrite.fitArtMeshContour(resolver, value.source());
                },
                () -> !updated[0]
                        || (floats(
                                                        handles()
                                                                .artMeshSourcePositions()
                                                                .invoke(value.source()),
                                                        "Editor ArtMesh source positions")
                                                .length
                                        > 0
                                && ints(
                                                        handles()
                                                                .artMeshSourceIndices()
                                                                .invoke(value.source()),
                                                        "Editor ArtMesh indices")
                                                .length
                                        > 0));
        return updated[0];
    }

    /**
     * Value.
     *
     * @param modelSource the model source
     * @param value the value
     * @return the auto connect art mesh
     */
    public boolean autoConnectArtMesh(final Object modelSource, final ObjectRef value) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism auto-connect ArtMesh", () -> autoConnectArtMesh(modelSource, value));
        }
        requireWriteAuthorized(Kind.ART_MESH);
        final boolean[] updated = new boolean[1];
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Auto-connect ArtMesh",
                () -> {
                    updated[0] = NativeArtMeshTopologyWrite.autoConnectMesh(resolver, value.source());
                },
                () -> !updated[0]
                        || (floats(
                                                        handles()
                                                                .artMeshSourcePositions()
                                                                .invoke(value.source()),
                                                        "Editor ArtMesh source positions")
                                                .length
                                        > 0
                                && ints(
                                                        handles()
                                                                .artMeshSourceIndices()
                                                                .invoke(value.source()),
                                                        "Editor ArtMesh indices")
                                                .length
                                        > 0));
        return updated[0];
    }

    /**
     * Grid.
     *
     * @param value the value
     * @param modelSource the model source
     * @param grid the grid
     */
    public void replaceWarpGrid(final Object modelSource, final DeformerRef value, final WarpGrid grid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                replaceWarpGrid(modelSource, value, grid);
                return null;
            });
            return;
        }
        Objects.requireNonNull(grid, "grid");
        requireWriteAuthorized(Kind.WARP);
        if (grid.equals(core.warpGrid(value.source(), value.instance()))) return;
        final Object form = core.deformerForm(value.instance());
        final int originalRows = integer(handles().warpSourceRow().invoke(value.source()), "Editor Warp row count");
        final int originalColumns =
                integer(handles().warpSourceCol().invoke(value.source()), "Editor Warp column count");
        final boolean originalQuad =
                flag(handles().warpSourceQuadTransform().invoke(value.source()), "Editor Warp quad-transform flag");
        final float[] originalPositions = floats(
                        handles().warpFormPositions().invoke(form), "Editor Warp control points")
                .clone();
        final float[] positions = flattenArray(grid.controlPoints());
        final boolean resizing = grid.rows() != originalRows || grid.columns() != originalColumns;
        final List<WarpFormResize> formResizes = buildWarpFormResizes(
                value.source(), form, originalRows, originalColumns, originalPositions, grid, positions, resizing);
        if (authoringCoordinator != null
                && resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            final Runnable apply = () -> {
                handles().warpSourceSetRow().invoke(value.source(), Integer.valueOf(grid.rows()));
                handles().warpSourceSetCol().invoke(value.source(), Integer.valueOf(grid.columns()));
                handles().warpSourceSetQuadTransform().invoke(value.source(), Boolean.valueOf(grid.quadTransform()));
                applyWarpFormResizes(value.source(), formResizes, true);
            };
            final Runnable restore = () -> {
                handles().warpSourceSetRow().invoke(value.source(), Integer.valueOf(originalRows));
                handles().warpSourceSetCol().invoke(value.source(), Integer.valueOf(originalColumns));
                handles().warpSourceSetQuadTransform().invoke(value.source(), Boolean.valueOf(originalQuad));
                applyWarpFormResizes(value.source(), formResizes, false);
            };
            writeWarpGrid(
                    modelSource,
                    value.source(),
                    Optional.empty(),
                    apply,
                    () -> matchesWarpGrid(
                            value.source(), grid.rows(), grid.columns(), grid.quadTransform(), formResizes, true),
                    restore,
                    () -> matchesWarpGrid(
                            value.source(), originalRows, originalColumns, originalQuad, formResizes, false));
            return;
        }
        write(
                Kind.WARP,
                modelSource,
                value.source(),
                "Replace Warp grid",
                () -> {
                    try {
                        handles().warpSourceSetRow().invoke(value.source(), Integer.valueOf(grid.rows()));
                        handles().warpSourceSetCol().invoke(value.source(), Integer.valueOf(grid.columns()));
                        handles()
                                .warpSourceSetQuadTransform()
                                .invoke(value.source(), Boolean.valueOf(grid.quadTransform()));
                        applyWarpFormResizes(value.source(), formResizes, true);
                    } catch (RuntimeException failure) {
                        compensate(
                                "Warp grid",
                                failure,
                                () -> {
                                    handles().warpSourceSetRow().invoke(value.source(), Integer.valueOf(originalRows));
                                    handles()
                                            .warpSourceSetCol()
                                            .invoke(value.source(), Integer.valueOf(originalColumns));
                                    handles()
                                            .warpSourceSetQuadTransform()
                                            .invoke(value.source(), Boolean.valueOf(originalQuad));
                                    applyWarpFormResizes(value.source(), formResizes, false);
                                },
                                () -> matchesWarpGrid(
                                        value.source(),
                                        originalRows,
                                        originalColumns,
                                        originalQuad,
                                        formResizes,
                                        false));
                    }
                },
                () -> matchesWarpGrid(
                        value.source(), grid.rows(), grid.columns(), grid.quadTransform(), formResizes, true));
    }

    /**
     * Collects every stored Warp keyform (ordinary and BlendShape morphs) plus the live form so
     * changing grid divisions resamples all stored forms atomically without array-length corruption.
     */
    List<WarpFormResize> buildWarpFormResizes(
            final Object source,
            final Object activeForm,
            final int oldRows,
            final int oldCols,
            final float[] activeOriginal,
            final WarpGrid nextGrid,
            final float[] activeNext,
            final boolean resizing) {
        if (!resizing) {
            return List.of(new WarpFormResize(activeForm, activeOriginal, activeNext));
        }
        final List<Object> storedForms = readStoredWarpForms(source);
        final int expectedOldLength = (oldRows + 1) * (oldCols + 1) * 2;
        final List<WarpFormResize> resizes = new ArrayList<>(storedForms.size() + 1);
        boolean activeIncluded = false;
        for (Object stored : storedForms) {
            final float[] oldPos = floats(handles().warpFormPositions().invoke(stored), "Warp stored positions")
                    .clone();
            if (oldPos.length != expectedOldLength) {
                throw new IllegalStateException("Stored Warp keyform length does not match source grid dimensions");
            }
            final boolean useCallerNext = stored == activeForm || storedForms.size() == 1;
            final float[] nextPos = useCallerNext
                    ? activeNext
                    : resampleWarpPositions(oldPos, oldRows, oldCols, nextGrid.rows(), nextGrid.columns());
            resizes.add(new WarpFormResize(stored, oldPos, nextPos));
            if (stored == activeForm) {
                activeIncluded = true;
            }
        }
        if (!activeIncluded) {
            resizes.add(new WarpFormResize(activeForm, activeOriginal, activeNext));
        }
        return List.copyOf(resizes);
    }

    List<Object> readStoredWarpForms(final Object source) {
        try {
            final Object raw = handles().warpSourceKeyforms().invoke(source);
            if (!(raw instanceof List<?> list) || list.isEmpty()) {
                return List.of();
            }
            final List<Object> unique = new ArrayList<>(list.size());
            for (Object candidate : list) {
                if (candidate == null) continue;
                boolean seen = false;
                for (Object existing : unique) {
                    if (existing == candidate) {
                        seen = true;
                        break;
                    }
                }
                if (!seen) {
                    unique.add(candidate);
                }
            }
            return unique;
        } catch (RuntimeException unavailableInMinimalFixture) {
            return List.of();
        }
    }

    void applyWarpFormResizes(final Object source, final List<WarpFormResize> resizes, final boolean useNext) {
        for (WarpFormResize entry : resizes) {
            final float[] target = useNext ? entry.nextPositions() : entry.originalPositions();
            handles().warpFormSetPositions().invoke(entry.form(), target.clone());
            try {
                handles().formSetUpdated().invoke(entry.form());
            } catch (RuntimeException ignored) {
                // Optional refresh selector in minimal fixtures.
            }
        }
        try {
            handles().deformerSourceSetUpdatedFlag().invoke(source);
        } catch (RuntimeException ignored) {
            // Optional refresh selector in minimal fixtures.
        }
    }

    /**
     * Bilinearly resamples row-major Warp control coordinates from one grid resolution to another.
     *
     * @param oldCols the old cols
     * @param newCols the new cols
     * @param oldPositions the old positions
     * @param newRows the new rows
     * @param oldRows the old rows
     * @return the resample warp positions
     */
    public static float[] resampleWarpPositions(
            final float[] oldPositions, final int oldRows, final int oldCols, final int newRows, final int newCols) {
        final int oldStride = oldCols + 1;
        final int newStride = newCols + 1;
        final float[] out = new float[(newRows + 1) * newStride * 2];
        for (int r = 0; r <= newRows; r++) {
            final double v = (double) r * oldRows / newRows;
            final int r0 = Math.min(oldRows - 1, Math.max(0, (int) Math.floor(v)));
            final double tv = v - r0;
            for (int c = 0; c <= newCols; c++) {
                final double u = (double) c * oldCols / newCols;
                final int c0 = Math.min(oldCols - 1, Math.max(0, (int) Math.floor(u)));
                final double tu = u - c0;
                final int i00 = (r0 * oldStride + c0) * 2;
                final int i10 = (r0 * oldStride + c0 + 1) * 2;
                final int i01 = ((r0 + 1) * oldStride + c0) * 2;
                final int i11 = ((r0 + 1) * oldStride + c0 + 1) * 2;
                final double x0 = oldPositions[i00] * (1.0 - tu) + oldPositions[i10] * tu;
                final double y0 = oldPositions[i00 + 1] * (1.0 - tu) + oldPositions[i10 + 1] * tu;
                final double x1 = oldPositions[i01] * (1.0 - tu) + oldPositions[i11] * tu;
                final double y1 = oldPositions[i01 + 1] * (1.0 - tu) + oldPositions[i11 + 1] * tu;
                final int dst = (r * newStride + c) * 2;
                out[dst] = (float) (x0 * (1.0 - tv) + x1 * tv);
                out[dst + 1] = (float) (y0 * (1.0 - tv) + y1 * tv);
            }
        }
        return out;
    }

    boolean matchesWarpGrid(
            final Object source,
            final int rows,
            final int columns,
            final boolean quad,
            final List<WarpFormResize> resizes,
            final boolean useNext) {
        if (rows != integer(handles().warpSourceRow().invoke(source), "Editor Warp row count")
                || columns != integer(handles().warpSourceCol().invoke(source), "Editor Warp column count")
                || quad
                        != flag(
                                handles().warpSourceQuadTransform().invoke(source),
                                "Editor Warp quad-transform flag")) {
            return false;
        }
        for (WarpFormResize entry : resizes) {
            final float[] expected = useNext ? entry.nextPositions() : entry.originalPositions();
            if (!java.util.Arrays.equals(
                    expected,
                    floats(handles().warpFormPositions().invoke(entry.form()), "Editor Warp control points"))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Replace bezier grid.
     *
     * @param modelSource the model source
     * @param grid the grid
     * @param source the source
     */
    public void replaceBezierGrid(
            Object modelSource, Object source, dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid grid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch(BEZIER_EDIT, () -> {
                replaceBezierGrid(modelSource, source, grid);
                return null;
            });
            return;
        }
        requireWriteAuthorized(Kind.WARP);
        var before = bezierGrid(source, grid.level()).orElseThrow();
        if (before.equals(grid)) return;
        Objects.requireNonNull(authoringCoordinator);
        writeWarpGrid(
                modelSource,
                source,
                Optional.of(NativeWarpBezierBridge.extension(resolver, source, grid.level())
                        .orElseThrow()),
                () -> NativeWarpBezierBridge.update(resolver, source, grid),
                () -> bezierGrid(source, grid.level()).equals(Optional.of(grid)),
                () -> NativeWarpBezierBridge.update(resolver, source, before),
                () -> bezierGrid(source, before.level()).equals(Optional.of(before)));
    }

    /** Cubism stores Bezier divisions outside the Warp handler's Undo snapshot. */
    void writeWarpGrid(
            final Object modelSource,
            final Object source,
            final Optional<Object> extension,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.warp-deformer.replace-grid";
        final String label = extension.isPresent() ? BEZIER_EDIT : "Replace Warp grid";
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("grid"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.warp-grid-summary"));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.WARP, false);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":warp:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object undo;
                            if (extension.isPresent()) {
                                undo = handles()
                                        .constructors()
                                        .newSimpleUndoCreate()
                                        .construct(transactionLabel, extension.get(), null);
                            } else {
                                final Object handler = handles()
                                        .parameterControllableSourceHandler()
                                        .invoke(source);
                                undo = EditorObjectCallSiteRouting.undoSite(handles(), UndoKind.ALL_EDIT)
                                        .invoke(handler, transactionLabel);
                            }
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Warp grid Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    /**
     * Replace rotation form.
     *
     * @param modelSource the model source
     * @param value the value
     * @param form the form
     */
    public void replaceRotationForm(
            final Object modelSource, final DeformerRef value, final RotationDeformerForm form) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                replaceRotationForm(modelSource, value, form);
                return null;
            });
            return;
        }
        Objects.requireNonNull(form, "form");
        requireWriteAuthorized(Kind.ROTATION);
        final RotationDeformerForm original = core.rotationForm(value.instance());
        if (form.equals(original)) return;
        final Object current = core.deformerForm(value.instance());
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            write(
                    Kind.ROTATION,
                    modelSource,
                    value.source(),
                    "Replace Rotation form",
                    () -> {
                        try {
                            setRotationForm(current, form);
                        } catch (RuntimeException failure) {
                            compensate(
                                    "Rotation form",
                                    failure,
                                    () -> setRotationForm(current, original),
                                    () -> original.equals(core.rotationForm(value.instance())));
                        }
                    },
                    () -> form.equals(core.rotationForm(value.instance())));
            return;
        }
        writeRotationForm(
                modelSource,
                value.source(),
                () -> setRotationForm(current, form),
                () -> form.equals(core.rotationForm(value.instance())),
                () -> setRotationForm(current, original),
                () -> original.equals(core.rotationForm(value.instance())));
    }

    void writeRotationForm(
            final Object modelSource,
            final Object source,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.rotation-deformer.replace-form";
        final String label = "Replace Rotation form";
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("ROTATION_DEFORMER", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("form"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.rotation-form-summary"));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ROTATION, false);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":rotation:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(source);
                            final Object undo = EditorObjectCallSiteRouting.undoSite(handles(), UndoKind.ALL_EDIT)
                                    .invoke(handler, transactionLabel);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Rotation form Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    void setRotationForm(final Object current, final RotationDeformerForm form) {
        handles().rotationFormSetAngle().invoke(current, Float.valueOf(form.angle()));
        handles().rotationFormSetOriginX().invoke(current, Float.valueOf(form.originX()));
        handles().rotationFormSetOriginY().invoke(current, Float.valueOf(form.originY()));
        handles().rotationFormSetScale().invoke(current, Float.valueOf(form.scale()));
        handles().rotationFormSetReflectX().invoke(current, Boolean.valueOf(form.reflectedX()));
        handles().rotationFormSetReflectY().invoke(current, Boolean.valueOf(form.reflectedY()));
    }

    @Override
    public void writeArtMeshProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism ArtMesh property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            writeEnvelope(
                    undoKind,
                    Kind.ART_MESH,
                    modelSource,
                    List.of(objectSource),
                    label,
                    mutation,
                    applied,
                    undoKind != UndoKind.ALL_EDIT);
            return;
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.art-mesh.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final Optional<ArtMeshPropertyCapture> before = ArtMeshPropertyCapture.capture(resolver, form, property);
        final HistoryEntryDetail pending = before.map(value -> value.detail(label, origin, Optional.empty()))
                .orElseGet(() -> new HistoryEntryDetail(
                        label,
                        HistoryAction.DetailLevel.PARTIAL,
                        origin,
                        List.of(new HistoryTarget(
                                "ART_MESH", Optional.of(core.objectId(objectSource)), Optional.empty())),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of(property),
                                Optional.empty(),
                                Optional.empty())),
                        Optional.empty(),
                        Optional.of("history.capture.before-unavailable")));
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        // Stored batches support immediate source readback. Instance evaluation stays
        // immediate unless an explicit source-only barrier is active; parent conversions
        // and geometry-changing properties retain their ordinary update path. Draw order
        // is also a stored scalar, including the default form, and may share this barrier.
        // Culling is a stored source flag too: a bulk authoring run sets it on every new
        // object, and evaluating each one would rebuild the whole model per flag.
        final boolean deferPanels = "keyformPositionsBatch".equals(property)
                || "keyformDrawOrdersBatch".equals(property)
                || "keyformValuesBatch".equals(property)
                || "drawOrder".equals(property)
                || "culling".equals(property)
                || (OPACITY_PROPERTY.equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                                operationId,
                                binding.modelIdentity() + ":artmesh:" + core.objectId(objectSource),
                                label,
                                (edit, transactionLabel) -> {
                                    final Object handler = handles()
                                            .parameterControllableSourceHandler()
                                            .invoke(objectSource);
                                    final Object undo = EditorObjectCallSiteRouting.undoSite(handles(), undoKind)
                                            .invoke(handler, transactionLabel);
                                    if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                        throw new IllegalStateException("Artmesh Undo admission failed");
                                    }
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                update.run();
                                                return null;
                                            });
                                    handles().undoAddListener().invoke(undo, listener);
                                },
                                () -> {
                                    mutation.run();
                                    if (deferPanels)
                                        authoringCoordinator.evaluateStoredSource(
                                                binding,
                                                modelSource,
                                                () -> handles()
                                                        .modelSourceUpdateInstances()
                                                        .invoke(modelSource));
                                    else update.run();
                                },
                                applied,
                                () -> {
                                    compensation.run();
                                    update.run();
                                },
                                () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                        || restored.getAsBoolean(),
                                refreshRequirements,
                                pending)
                        .withCaptureAfter(() -> {
                            if (!binding.equals(authoringBinding.get()))
                                throw new IllegalStateException("Artmesh capture binding changed");
                            return before.map(value -> value.detail(
                                            label, origin, ArtMeshPropertyCapture.capture(resolver, form, property)))
                                    .orElse(pending);
                        }));
    }

    /**
     * Write art path property.
     *
     * @param undoKind the undo kind
     * @param mutation the mutation
     * @param applied the applied
     * @param modelSource the model source
     * @param label the label
     * @param property the property
     * @param restored the restored
     * @param objectSource the object source
     * @param compensation the compensation
     */
    public void writeArtPathProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism ArtPath property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            writeEnvelope(
                    undoKind,
                    Kind.ART_MESH,
                    modelSource,
                    List.of(objectSource),
                    label,
                    mutation,
                    applied,
                    undoKind != UndoKind.ALL_EDIT);
            return;
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.art-path.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget("ART_PATH", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        final boolean deferPanels = "keyformValuesBatch".equals(property)
                || "keyformControlPoints".equals(property)
                || "drawOrder".equals(property)
                || (("multiplyColor".equals(property) || "screenColor".equals(property))
                        && authoringCoordinator.sourceBatchActive())
                || (OPACITY_PROPERTY.equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":artpath:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(objectSource);
                            final Object undo = EditorObjectCallSiteRouting.undoSite(handles(), undoKind)
                                    .invoke(handler, transactionLabel);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("ArtPath Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            if (deferPanels)
                                authoringCoordinator.evaluateStoredSource(
                                        binding,
                                        modelSource,
                                        () -> handles()
                                                .modelSourceUpdateInstances()
                                                .invoke(modelSource));
                            else update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        refreshRequirements,
                        detail));
    }

    /**
     * Write glue keyform property.
     *
     * @param mutation the mutation
     * @param applied the applied
     * @param modelSource the model source
     * @param label the label
     * @param property the property
     * @param objectSource the object source
     * @param restored the restored
     * @param compensation the compensation
     * @param undoKind the undo kind
     */
    public void writeGlueKeyformProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Glue keyform property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Stored Glue keyform writes require the authoring transaction coordinator.");
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.glue.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget("GLUE", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final Object app = handles().appControllerInstance().invokeStatic();
        final Runnable update = () -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        final boolean deferPanels = "keyformValuesBatch".equals(property)
                || ("intensity".equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":glue:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = handles()
                                    .parameterControllableSourceHandler()
                                    .invoke(objectSource);
                            final Object undo = EditorObjectCallSiteRouting.undoSite(handles(), undoKind)
                                    .invoke(handler, transactionLabel);
                            if (!Boolean.TRUE.equals(handles().undoAdd().invoke(edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Glue Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            handles().undoAddListener().invoke(undo, listener);
                        },
                        () -> {
                            mutation.run();
                            if (deferPanels)
                                authoringCoordinator.evaluateStoredSource(
                                        binding,
                                        modelSource,
                                        () -> handles()
                                                .modelSourceUpdateInstances()
                                                .invoke(modelSource));
                            else update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        refreshRequirements,
                        detail));
    }

    @Override
    public abstract void requireWriteAuthorized(final Kind kind);

    @Override
    abstract void writeEnvelope(
            final UndoKind undoKind,
            final Kind kind,
            final Object modelSource,
            final List<Object> undoObjectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final boolean inspectorRefresh);

    /**
     * Auto generate art mesh.
     *
     * @param value the value
     * @param modelSource the model source
     * @param options the options
     * @return the auto generate art mesh
     */
    public abstract boolean autoGenerateArtMesh(
            final Object modelSource,
            final ObjectRef value,
            final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options);
}
