package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;

/** Immutable, host-detached Part projection safe to retain from an event callback. */
final class DetachedPart implements Part {
    private final PartId id;
    private final String name;
    private final float opacity;
    private final int parentIndex;
    private final DetachedValue<Boolean> visible;
    private final DetachedValue<Boolean> locked;

    private DetachedPart(
            final PartId id,
            final String name,
            final float opacity,
            final int parentIndex,
            final DetachedValue<Boolean> visible,
            final DetachedValue<Boolean> locked) {
        this.id = id;
        this.name = name;
        this.opacity = opacity;
        this.parentIndex = parentIndex;
        this.visible = visible;
        this.locked = locked;
    }

    static DetachedPart observed(final PartId id, final String name, final float opacity) {
        return new DetachedPart(
                Objects.requireNonNull(id, "id"),
                Objects.requireNonNull(name, "name"),
                opacity,
                -1,
                DetachedValue.unavailable("visible"),
                DetachedValue.unavailable("locked"));
    }

    static DetachedPart observedVisible(final PartId id, final String name, final boolean visible) {
        return new DetachedPart(
                Objects.requireNonNull(id, "id"),
                Objects.requireNonNull(name, "name"),
                Float.NaN,
                -1,
                DetachedValue.available("visible", visible),
                DetachedValue.unavailable("locked"));
    }

    static DetachedPart observedLocked(final PartId id, final String name, final boolean locked) {
        return new DetachedPart(
                Objects.requireNonNull(id, "id"),
                Objects.requireNonNull(name, "name"),
                Float.NaN,
                -1,
                DetachedValue.unavailable("visible"),
                DetachedValue.available("locked", locked));
    }

    static DetachedPart capture(final Part part, final String name, final float opacity) {
        final Part source = Objects.requireNonNull(part, "part");
        return new DetachedPart(
                source.id(),
                Objects.requireNonNull(name, "name"),
                opacity,
                source.parentIndex(),
                DetachedValue.capture("visible", source::visible),
                DetachedValue.capture("locked", source::locked));
    }

    static DetachedPart captureVisible(final Part part, final boolean visible) {
        final Part source = Objects.requireNonNull(part, "part");
        return new DetachedPart(
                source.id(),
                Objects.requireNonNull(source.name(), "name"),
                source.getOpacity(),
                source.parentIndex(),
                DetachedValue.available("visible", visible),
                DetachedValue.capture("locked", source::locked));
    }

    static DetachedPart captureLocked(final Part part, final boolean locked) {
        final Part source = Objects.requireNonNull(part, "part");
        return new DetachedPart(
                source.id(),
                Objects.requireNonNull(source.name(), "name"),
                source.getOpacity(),
                source.parentIndex(),
                DetachedValue.capture("visible", source::visible),
                DetachedValue.available("locked", locked));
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
    public boolean visible() {
        return visible.get();
    }

    @Override
    public boolean locked() {
        return locked.get();
    }

    @Override
    public void setName(final String name) {
        throw detached();
    }

    @Override
    public void setOpacity(final float opacity) {
        throw detached();
    }

    @Override
    public void setVisible(final boolean visible) {
        throw detached();
    }

    @Override
    public void setLocked(final boolean locked) {
        throw detached();
    }

    private static UnsupportedOperationException detached() {
        return new UnsupportedOperationException("Event Part snapshots are read-only and host-detached.");
    }
}
