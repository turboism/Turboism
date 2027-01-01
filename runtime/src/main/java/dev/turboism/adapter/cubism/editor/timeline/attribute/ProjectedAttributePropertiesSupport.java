package dev.turboism.adapter.cubism.editor.timeline.attribute;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Native property read/write helpers for projected animation attributes, keeping attribute flag,
 * adaptation mode, and {@code CMvAttrF} repeat/read-only mutations event-driven and post-verified
 * on the host EDT.
 */
public final class ProjectedAttributePropertiesSupport {

    /**
     * Predicate converting a raw host boolean return value into a primitive flag.
     */
    @FunctionalInterface
    public interface FlagReader {
        /**
         * Reads a boolean flag from a raw host return value.
         *
         * @param raw raw host return value
         * @param label diagnostic label for error messages
         * @return boolean flag value
         */
        boolean read(Object raw, String label);
    }

    /**
     * Writer executing an attribute mutation on the host EDT inside a single host undo transaction
     * with post-write verification.
     */
    @FunctionalInterface
    public interface AttributeWriter {
        /**
         * Dispatches an attribute mutation on the host EDT and verifies the resulting host state.
         *
         * @param dispatchLabel host EDT dispatch diagnostic label
         * @param undoLabel undo step label
         * @param mutation mutation runnable executed on the host EDT
         * @param verifier post-write state verification predicate
         */
        void write(String dispatchLabel, String undoLabel, Runnable mutation, BooleanSupplier verifier);
    }

    /**
     * Host-bridge seam supplied by the owning timeline attribute projection so this helper package
     * remains decoupled from the parent timeline package.
     *
     * @param requireCurrent ensures the owning timeline snapshot is still current
     * @param requireWriteAuthorization ensures timeline writes are authorized
     * @param requireAttributeInstance verifies the host attribute object is an {@code ICMvAttr}
     * @param flagReader converts raw host boolean return values into primitive flags
     * @param unavailable creates an availability exception for unrecognized host values
     * @param writer executes a single-undo attribute write with post-write verification
     * @param propertiesCallSites supplier of prebound attribute property call sites
     * @param attrSetFreezeMode supplier of {@code ICMvAttr.setFreezeMode(boolean)} call site
     * @param attrFReadOnly supplier of {@code CMvAttrF.isReadOnly()} call site
     */
    public record HostAccess(
            Runnable requireCurrent,
            Runnable requireWriteAuthorization,
            Consumer<Object> requireAttributeInstance,
            FlagReader flagReader,
            Function<String, RuntimeException> unavailable,
            AttributeWriter writer,
            Supplier<GeneratedTimelineAttributePropertiesCallSites> propertiesCallSites,
            Supplier<VerifiedMethodCallSite> attrSetFreezeMode,
            Supplier<VerifiedMethodCallSite> attrFReadOnly) {

        void checkCurrent() {
            requireCurrent.run();
        }

        void checkWriteAuthorization() {
            requireWriteAuthorization.run();
        }

        void checkAttributeInstance(final Object attribute) {
            requireAttributeInstance.accept(attribute);
        }

        boolean flag(final Object raw, final String label) {
            return flagReader.read(raw, label);
        }

        RuntimeException unavailableException(final String message) {
            return unavailable.apply(message);
        }

        void writeAttribute(
                final String dispatchLabel,
                final String undoLabel,
                final Runnable mutation,
                final BooleanSupplier verifier) {
            writer.write(dispatchLabel, undoLabel, mutation, verifier);
        }

        GeneratedTimelineAttributePropertiesCallSites callSites() {
            return propertiesCallSites.get();
        }

        VerifiedMethodCallSite setFreezeModeCallSite() {
            return attrSetFreezeMode.get();
        }

        VerifiedMethodCallSite fReadOnlyCallSite() {
            return attrFReadOnly.get();
        }
    }

    private final HostAccess access;
    private final Object attribute;
    private final AnimationAttributeKind kind;

    /**
     * Creates a property support helper for one projected attribute instance.
     *
     * @param access host-bridge seam for timeline reads, writes, and call sites
     * @param attribute host {@code ICMvAttr} instance
     * @param kind projected attribute value kind
     */
    public ProjectedAttributePropertiesSupport(
            final HostAccess access, final Object attribute, final AnimationAttributeKind kind) {
        this.access = Objects.requireNonNull(access, "access");
        this.attribute = attribute;
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Updates the attribute's freeze flag via {@code setEditable(boolean)} and post-verifies
     * {@code ICMvAttr.isFreezeMode() == !editable}.
     *
     * @param editable {@code true} to unfreeze the attribute; {@code false} to freeze it
     */
    public void setEditable(final boolean editable) {
        access.checkWriteAuthorization();
        final boolean targetFreezeMode = !editable;
        access.writeAttribute(
                "Cubism animation attribute editable write",
                "Turboism: Set Animation Attribute Editable",
                () -> access.setFreezeModeCallSite().invoke(attribute, targetFreezeMode),
                () -> access.flag(
                                access.callSites().attrFreezeMode().invoke(attribute),
                                "Editor animation attribute freeze mode")
                        == targetFreezeMode);
    }

    /**
     * Reads the attribute's own freeze flag ({@code ICMvAttr.isFreezeMode()}).
     *
     * @return {@code true} if frozen
     */
    public boolean freezeMode() {
        return EditorHostThread.dispatch("Cubism animation attribute freezeMode read", () -> {
            access.checkCurrent();
            access.checkAttributeInstance(attribute);
            return access.flag(
                    access.callSites().attrFreezeMode().invoke(attribute), "Editor animation attribute freeze mode");
        });
    }

    /**
     * Writes the attribute's own freeze flag ({@code ICMvAttr.setFreezeMode(boolean)}).
     *
     * @param freezeMode {@code true} to freeze the attribute
     */
    public void setFreezeMode(final boolean freezeMode) {
        access.checkWriteAuthorization();
        access.writeAttribute(
                "Cubism animation attribute freezeMode write",
                "Turboism: Set Animation Attribute Freeze Mode",
                () -> access.setFreezeModeCallSite().invoke(attribute, freezeMode),
                () -> access.flag(
                                access.callSites().attrFreezeMode().invoke(attribute),
                                "Editor animation attribute freeze mode")
                        == freezeMode);
    }

    /**
     * Reads whether the attribute is marked shy ({@code ICMvAttr.isShyMode()}).
     *
     * @return {@code true} if shy mode is enabled
     */
    public boolean shyMode() {
        return EditorHostThread.dispatch("Cubism animation attribute shyMode read", () -> {
            access.checkCurrent();
            access.checkAttributeInstance(attribute);
            return access.flag(
                    access.callSites().attrShyMode().invoke(attribute), "Editor animation attribute shy mode");
        });
    }

    /**
     * Writes whether the attribute is marked shy ({@code ICMvAttr.setShyMode(boolean)}).
     *
     * @param shyMode {@code true} to enable shy mode
     */
    public void setShyMode(final boolean shyMode) {
        access.checkWriteAuthorization();
        access.writeAttribute(
                "Cubism animation attribute shyMode write",
                "Turboism: Set Animation Attribute Shy Mode",
                () -> access.callSites().attrSetShyMode().invoke(attribute, shyMode),
                () -> access.flag(
                                access.callSites().attrShyMode().invoke(attribute),
                                "Editor animation attribute shy mode")
                        == shyMode);
    }

    /**
     * Reads the attribute's adaptation mode ({@code ICMvAttr.getAdaptType()}).
     *
     * @return adaptation mode
     */
    public AnimationAttribute.AdaptType adaptType() {
        return EditorHostThread.dispatch("Cubism animation attribute adaptType read", () -> {
            access.checkCurrent();
            access.checkAttributeInstance(attribute);
            return decodeAdaptType(access.callSites().attrAdaptType().invoke(attribute));
        });
    }

    /**
     * Writes the attribute's adaptation mode ({@code ICMvAttr.setAdaptType(AdaptType)}).
     *
     * @param adaptType non-null adaptation mode
     */
    public void setAdaptType(final AnimationAttribute.AdaptType adaptType) {
        Objects.requireNonNull(adaptType, "adaptType");
        access.checkWriteAuthorization();
        access.writeAttribute(
                "Cubism animation attribute adaptType write",
                "Turboism: Set Animation Attribute Adapt Type",
                () -> {
                    final Object target =
                            adaptTypeHandle(access.callSites(), adaptType).readStatic();
                    access.callSites().attrSetAdaptType().invoke(attribute, target);
                },
                () -> Objects.equals(
                        access.callSites().attrAdaptType().invoke(attribute),
                        adaptTypeHandle(access.callSites(), adaptType).readStatic()));
    }

    /**
     * Reads whether float repeat wrapping ({@code CMvAttrF.isRepeat()}) is enabled.
     *
     * @return {@code true} if repeat is enabled on a float attribute
     */
    public boolean repeat() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return false;
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeat read", () -> {
            access.checkCurrent();
            return access.flag(
                    access.callSites().attrFRepeat().invoke(attribute), "Editor animation float attribute repeat");
        });
    }

    /**
     * Writes whether float repeat wrapping ({@code CMvAttrF.setRepeat(boolean)}) is enabled.
     *
     * @param repeat {@code true} to enable repeat wrapping
     */
    public void setRepeat(final boolean repeat) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("repeat only applies to float attributes");
        }
        access.checkWriteAuthorization();
        access.writeAttribute(
                "Cubism animation float attribute repeat write",
                "Turboism: Set Animation Attribute Repeat",
                () -> access.callSites().attrFSetRepeat().invoke(attribute, repeat),
                () -> access.flag(
                                access.callSites().attrFRepeat().invoke(attribute),
                                "Editor animation float attribute repeat")
                        == repeat);
    }

    /**
     * Reads the lower repeat wrap bound ({@code CMvAttrF.getRepeatMin()}) for a float attribute.
     *
     * @return optional lower bound
     */
    public OptionalDouble repeatMin() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return OptionalDouble.empty();
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeatMin read", () -> {
            access.checkCurrent();
            return OptionalDouble.of(readDouble(
                    access.callSites().attrFRepeatMin().invoke(attribute),
                    "Editor animation float attribute repeatMin"));
        });
    }

    /**
     * Reads the upper repeat wrap bound ({@code CMvAttrF.getRepeatMax()}) for a float attribute.
     *
     * @return optional upper bound
     */
    public OptionalDouble repeatMax() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return OptionalDouble.empty();
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeatMax read", () -> {
            access.checkCurrent();
            return OptionalDouble.of(readDouble(
                    access.callSites().attrFRepeatMax().invoke(attribute),
                    "Editor animation float attribute repeatMax"));
        });
    }

    /**
     * Writes the float repeat wrap range ({@code setRepeatMin}/{@code setRepeatMax}) in one undo
     * step.
     *
     * @param min finite lower bound ({@code <= max})
     * @param max finite upper bound ({@code >= min})
     */
    public void setRepeatRange(final float min, final float max) {
        if (!Float.isFinite(min) || !Float.isFinite(max)) {
            throw new IllegalArgumentException("repeat range bounds must be finite");
        }
        if (min > max) {
            throw new IllegalArgumentException("repeatMin must be <= repeatMax");
        }
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("repeat range only applies to float attributes");
        }
        access.checkWriteAuthorization();
        final double minValue = min;
        final double maxValue = max;
        access.writeAttribute(
                "Cubism animation float attribute repeatRange write",
                "Turboism: Set Animation Attribute Repeat Range",
                () -> {
                    access.callSites().attrFSetRepeatMin().invoke(attribute, minValue);
                    access.callSites().attrFSetRepeatMax().invoke(attribute, maxValue);
                },
                () -> Double.compare(
                                        readDouble(
                                                access.callSites()
                                                        .attrFRepeatMin()
                                                        .invoke(attribute),
                                                "Editor animation float attribute repeatMin"),
                                        minValue)
                                == 0
                        && Double.compare(
                                        readDouble(
                                                access.callSites()
                                                        .attrFRepeatMax()
                                                        .invoke(attribute),
                                                "Editor animation float attribute repeatMax"),
                                        maxValue)
                                == 0);
    }

    /**
     * Reads whether the float attribute is marked read-only ({@code CMvAttrF.isReadOnly()}).
     *
     * @return {@code true} if read-only on a float attribute
     */
    public boolean readOnly() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return false;
        }
        return EditorHostThread.dispatch("Cubism animation float attribute readOnly read", () -> {
            access.checkCurrent();
            return access.flag(
                    access.fReadOnlyCallSite().invoke(attribute), "Editor animation float attribute readOnly");
        });
    }

    /**
     * Writes whether the float attribute is marked read-only ({@code CMvAttrF.setReadOnly(boolean)}).
     *
     * @param readOnly {@code true} to mark read-only
     */
    public void setReadOnly(final boolean readOnly) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("readOnly only applies to float attributes");
        }
        access.checkWriteAuthorization();
        access.writeAttribute(
                "Cubism animation float attribute readOnly write",
                "Turboism: Set Animation Attribute Read-Only",
                () -> access.callSites().attrFSetReadOnly().invoke(attribute, readOnly),
                () -> access.flag(
                                access.fReadOnlyCallSite().invoke(attribute),
                                "Editor animation float attribute readOnly")
                        == readOnly);
    }

    private AnimationAttribute.AdaptType decodeAdaptType(final Object raw) {
        if (raw == null) {
            return AnimationAttribute.AdaptType.UNDEFINED;
        }
        final GeneratedTimelineAttributePropertiesCallSites ap = access.callSites();
        if (Objects.equals(raw, ap.attrAdaptTypeUndefined().readStatic())) {
            return AnimationAttribute.AdaptType.UNDEFINED;
        }
        if (Objects.equals(raw, ap.attrAdaptTypeAbsolute().readStatic())) {
            return AnimationAttribute.AdaptType.ABSOLUTE;
        }
        if (Objects.equals(raw, ap.attrAdaptTypeRelative().readStatic())) {
            return AnimationAttribute.AdaptType.RELATIVE;
        }
        throw access.unavailableException("Editor animation attribute adapt type value is unrecognized.");
    }

    private static VerifiedFieldHandle adaptTypeHandle(
            final GeneratedTimelineAttributePropertiesCallSites callSites,
            final AnimationAttribute.AdaptType adaptType) {
        return switch (adaptType) {
            case UNDEFINED -> callSites.attrAdaptTypeUndefined();
            case ABSOLUTE -> callSites.attrAdaptTypeAbsolute();
            case RELATIVE -> callSites.attrAdaptTypeRelative();
        };
    }

    private double readDouble(final Object raw, final String label) {
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        throw access.unavailableException(label + " is invalid.");
    }
}
