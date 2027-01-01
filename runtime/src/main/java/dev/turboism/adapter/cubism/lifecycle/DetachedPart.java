package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;

/** Immutable, host-detached Part projection safe to retain from an event callback. */
public final class DetachedPart implements Part {
    private final PartId id;
    private final String name;
    private final float opacity;
    private final int parentIndex;

    private DetachedPart(final PartId id, final String name, final float opacity, final int parentIndex) {
        this.id = id;
        this.name = name;
        this.opacity = opacity;
        this.parentIndex = parentIndex;
    }

    /**
     * Creates a detached Part snapshot from observed identifier, name, and opacity values.
     *
     * @param id the part identifier
     * @param name the part name
     * @param opacity the part opacity
     * @return immutable host-detached part snapshot
     */
    public static DetachedPart observed(final PartId id, final String name, final float opacity) {
        return new DetachedPart(Objects.requireNonNull(id, "id"), Objects.requireNonNull(name, "name"), opacity, -1);
    }

    static DetachedPart capture(final Part part, final String name, final float opacity) {
        final Part source = Objects.requireNonNull(part, "part");
        return new DetachedPart(source.id(), Objects.requireNonNull(name, "name"), opacity, source.parentIndex());
    }

    @Override
    public PartId id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public float getOpacity() {
        return opacity;
    }

    @Override
    public int parentIndex() {
        return parentIndex;
    }

    @Override
    public void setName(final String name) {
        throw detached();
    }

    @Override
    public void setOpacity(final float opacity) {
        throw detached();
    }

    private static UnsupportedOperationException detached() {
        return new UnsupportedOperationException("Event Part snapshots are read-only and host-detached.");
    }
}
