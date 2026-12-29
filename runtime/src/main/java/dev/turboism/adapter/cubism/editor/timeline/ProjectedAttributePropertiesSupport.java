package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.model.AnimationAttributeAdaptType;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Native property read/write helpers for {@link ProjectedAttribute}, keeping attribute flag,
 * adaptation mode, and {@code CMvAttrF} repeat/read-only mutations event-driven and post-verified
 * on the host EDT.
 */
final class ProjectedAttributePropertiesSupport {

    private final ProjectedAttribute attr;
    private final EditorTimelineAccessCore core;
    private final Object attribute;
    private final Object sceneSource;
    private final Object fileContent;
    private final AnimationAttributeKind kind;

    private ProjectedAttributePropertiesSupport(final ProjectedAttribute attr) {
        this.attr = attr;
        this.core = attr.core;
        this.attribute = attr.attribute;
        this.sceneSource = attr.sceneSource;
        this.fileContent = attr.fileContent;
        this.kind = attr.kind;
    }

    static ProjectedAttributePropertiesSupport of(final ProjectedAttribute attr) {
        return new ProjectedAttributePropertiesSupport(attr);
    }

    void setEditable(final boolean editable) {
        core.requireWriteAuthorization();
        final boolean targetFreezeMode = !editable;
        EditorHostThread.dispatch("Cubism animation attribute editable write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Editable",
                    attr.attributeMutation(() ->
                            core.handles().trackCurve().attrSetFreezeMode().invoke(attribute, targetFreezeMode)),
                    () -> core.flag(
                                    core.handles()
                                            .attributeProperties()
                                            .attrFreezeMode()
                                            .invoke(attribute),
                                    "Editor animation attribute freeze mode")
                            == targetFreezeMode);
            return null;
        });
    }

    boolean freezeMode() {
        return EditorHostThread.dispatch("Cubism animation attribute freezeMode read", () -> {
            core.requireCurrent();
            core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
            return core.flag(
                    core.handles().attributeProperties().attrFreezeMode().invoke(attribute),
                    "Editor animation attribute freeze mode");
        });
    }

    void setFreezeMode(final boolean freezeMode) {
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation attribute freezeMode write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Freeze Mode",
                    attr.attributeMutation(() ->
                            core.handles().trackCurve().attrSetFreezeMode().invoke(attribute, freezeMode)),
                    () -> core.flag(
                                    core.handles()
                                            .attributeProperties()
                                            .attrFreezeMode()
                                            .invoke(attribute),
                                    "Editor animation attribute freeze mode")
                            == freezeMode);
            return null;
        });
    }

    boolean shyMode() {
        return EditorHostThread.dispatch("Cubism animation attribute shyMode read", () -> {
            core.requireCurrent();
            core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
            return core.flag(
                    core.handles().attributeProperties().attrShyMode().invoke(attribute),
                    "Editor animation attribute shy mode");
        });
    }

    void setShyMode(final boolean shyMode) {
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation attribute shyMode write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Shy Mode",
                    attr.attributeMutation(() -> core.handles()
                            .attributeProperties()
                            .attrSetShyMode()
                            .invoke(attribute, shyMode)),
                    () -> core.flag(
                                    core.handles()
                                            .attributeProperties()
                                            .attrShyMode()
                                            .invoke(attribute),
                                    "Editor animation attribute shy mode")
                            == shyMode);
            return null;
        });
    }

    AnimationAttributeAdaptType adaptType() {
        return EditorHostThread.dispatch("Cubism animation attribute adaptType read", () -> {
            core.requireCurrent();
            core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
            return decodeAdaptType(
                    core.handles().attributeProperties().attrAdaptType().invoke(attribute));
        });
    }

    void setAdaptType(final AnimationAttributeAdaptType adaptType) {
        Objects.requireNonNull(adaptType, "adaptType");
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation attribute adaptType write", () -> {
            final Object target = core.handles().adaptTypeHandle(adaptType).readStatic();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Adapt Type",
                    attr.attributeMutation(() -> core.handles()
                            .attributeProperties()
                            .attrSetAdaptType()
                            .invoke(attribute, target)),
                    () -> Objects.equals(
                            core.handles().attributeProperties().attrAdaptType().invoke(attribute), target));
            return null;
        });
    }

    boolean repeat() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return false;
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeat read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().attributeProperties().attrFRepeat().invoke(attribute),
                    "Editor animation float attribute repeat");
        });
    }

    void setRepeat(final boolean repeat) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("repeat only applies to float attributes");
        }
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation float attribute repeat write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Repeat",
                    attr.attributeMutation(() -> core.handles()
                            .attributeProperties()
                            .attrFSetRepeat()
                            .invoke(attribute, repeat)),
                    () -> core.flag(
                                    core.handles()
                                            .attributeProperties()
                                            .attrFRepeat()
                                            .invoke(attribute),
                                    "Editor animation float attribute repeat")
                            == repeat);
            return null;
        });
    }

    OptionalDouble repeatMin() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return OptionalDouble.empty();
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeatMin read", () -> {
            core.requireCurrent();
            return OptionalDouble.of(readDouble(
                    core.handles().attributeProperties().attrFRepeatMin().invoke(attribute),
                    "Editor animation float attribute repeatMin"));
        });
    }

    OptionalDouble repeatMax() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return OptionalDouble.empty();
        }
        return EditorHostThread.dispatch("Cubism animation float attribute repeatMax read", () -> {
            core.requireCurrent();
            return OptionalDouble.of(readDouble(
                    core.handles().attributeProperties().attrFRepeatMax().invoke(attribute),
                    "Editor animation float attribute repeatMax"));
        });
    }

    void setRepeatRange(final float min, final float max) {
        if (!Float.isFinite(min) || !Float.isFinite(max)) {
            throw new IllegalArgumentException("repeat range bounds must be finite");
        }
        if (min > max) {
            throw new IllegalArgumentException("repeatMin must be <= repeatMax");
        }
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("repeat range only applies to float attributes");
        }
        core.requireWriteAuthorization();
        final double minValue = min;
        final double maxValue = max;
        EditorHostThread.dispatch("Cubism animation float attribute repeatRange write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Repeat Range",
                    attr.attributeMutation(() -> {
                        core.handles().attributeProperties().attrFSetRepeatMin().invoke(attribute, minValue);
                        core.handles().attributeProperties().attrFSetRepeatMax().invoke(attribute, maxValue);
                    }),
                    () -> Double.compare(
                                            readDouble(
                                                    core.handles()
                                                            .attributeProperties()
                                                            .attrFRepeatMin()
                                                            .invoke(attribute),
                                                    "Editor animation float attribute repeatMin"),
                                            minValue)
                                    == 0
                            && Double.compare(
                                            readDouble(
                                                    core.handles()
                                                            .attributeProperties()
                                                            .attrFRepeatMax()
                                                            .invoke(attribute),
                                                    "Editor animation float attribute repeatMax"),
                                            maxValue)
                                    == 0);
            return null;
        });
    }

    boolean readOnly() {
        if (kind != AnimationAttributeKind.FLOAT) {
            return false;
        }
        return EditorHostThread.dispatch("Cubism animation float attribute readOnly read", () -> {
            core.requireCurrent();
            return core.flag(
                    core.handles().trackCurve().attrFReadOnly().invoke(attribute),
                    "Editor animation float attribute readOnly");
        });
    }

    void setReadOnly(final boolean readOnly) {
        if (kind != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException("readOnly only applies to float attributes");
        }
        core.requireWriteAuthorization();
        EditorHostThread.dispatch("Cubism animation float attribute readOnly write", () -> {
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Attribute Read-Only",
                    attr.attributeMutation(() -> core.handles()
                            .attributeProperties()
                            .attrFSetReadOnly()
                            .invoke(attribute, readOnly)),
                    () -> core.flag(
                                    core.handles().trackCurve().attrFReadOnly().invoke(attribute),
                                    "Editor animation float attribute readOnly")
                            == readOnly);
            return null;
        });
    }

    private AnimationAttributeAdaptType decodeAdaptType(final Object raw) {
        if (raw == null) {
            return AnimationAttributeAdaptType.UNDEFINED;
        }
        final TimelineAttributePropertiesCallSites ap = core.handles().attributeProperties();
        if (Objects.equals(raw, ap.attrAdaptTypeUndefined().readStatic())) {
            return AnimationAttributeAdaptType.UNDEFINED;
        }
        if (Objects.equals(raw, ap.attrAdaptTypeAbsolute().readStatic())) {
            return AnimationAttributeAdaptType.ABSOLUTE;
        }
        if (Objects.equals(raw, ap.attrAdaptTypeRelative().readStatic())) {
            return AnimationAttributeAdaptType.RELATIVE;
        }
        throw core.unavailable("Editor animation attribute adapt type value is unrecognized.");
    }

    private double readDouble(final Object raw, final String label) {
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        throw core.unavailable(label + " is invalid.");
    }
}
