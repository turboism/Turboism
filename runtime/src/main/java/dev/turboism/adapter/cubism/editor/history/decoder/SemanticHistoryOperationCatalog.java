package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Catalog of normalized domain operations admitted for projection.
 *
 * <p>This is the single source of truth for which target/property pairs the runtime trusts, and
 * for what kind of value each one carries. The native-entry mapping layer reads it instead of
 * keeping its own copy of the channel names, so a property cannot be recognised by the decoder and
 * forgotten by the mapping.</p>
 */
public final class SemanticHistoryOperationCatalog {

    private static final Set<HistoryEditContext.Kind> FORM_SCOPES = Set.of(
            HistoryEditContext.Kind.DEFAULT_FORM,
            HistoryEditContext.Kind.KEYFORM,
            HistoryEditContext.Kind.MORPH_KEYFORM);
    private static final Set<HistoryEditContext.Kind> OBJECT_SCOPE = Set.of(HistoryEditContext.Kind.OBJECT);
    private static final Set<HistoryEditContext.Kind> DOCUMENT_SCOPE = Set.of(HistoryEditContext.Kind.DOCUMENT);

    private static final Map<Key, Descriptor> DESCRIPTORS = Map.ofEntries(
            form("ART_MESH", "opacity", ValueKind.NUMBER),
            form("ART_MESH", "drawOrder", ValueKind.INTEGER),
            form("ART_MESH", "multiplyColor", ValueKind.COLOR),
            form("ART_MESH", "screenColor", ValueKind.COLOR),
            form("ART_MESH", "vertexPositions", ValueKind.BOUNDED_COLLECTION),
            form("ART_MESH", "translation", ValueKind.TEXT),
            object("ART_MESH", "name", ValueKind.TEXT),
            object("ART_MESH", "id", ValueKind.TEXT),
            object("ART_MESH", "visible", ValueKind.BOOLEAN),
            object("ART_MESH", "locked", ValueKind.BOOLEAN),
            object("ART_MESH", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("ART_MESH", "targetDeformer", ValueKind.TARGET_ID),
            object("ART_MESH", "culling", ValueKind.BOOLEAN),
            object("ART_MESH", "clippingMasks", ValueKind.TEXT),
            object("ART_MESH", "invertClippingMask", ValueKind.BOOLEAN),
            object("ART_MESH", "colorComposition", ValueKind.TEXT),
            object("ART_MESH", "alphaComposition", ValueKind.TEXT),
            object("ART_MESH", "userData", ValueKind.TEXT),
            object("ART_MESH", "meshTopology", ValueKind.BOUNDED_COLLECTION),
            object("ART_MESH", "uvs", ValueKind.BOUNDED_COLLECTION),
            object("ART_MESH", "selection", ValueKind.BOOLEAN),
            object("ART_MESH", "vertexSelection", ValueKind.INTEGER),
            object("ART_MESH", "keyforms", ValueKind.INTEGER),
            object("ART_MESH", "keyformBindings", ValueKind.INTEGER),
            object("ART_MESH", "labelColor", ValueKind.COLOR),
            form("ART_PATH", "opacity", ValueKind.NUMBER),
            form("ART_PATH", "drawOrder", ValueKind.INTEGER),
            form("ART_PATH", "multiplyColor", ValueKind.COLOR),
            form("ART_PATH", "screenColor", ValueKind.COLOR),
            form("ART_PATH", "controlPointPositions", ValueKind.BOUNDED_COLLECTION),
            form("ART_PATH", "controlPointWidths", ValueKind.BOUNDED_COLLECTION),
            form("ART_PATH", "controlPointOpacities", ValueKind.BOUNDED_COLLECTION),
            form("ART_PATH", "controlPointColors", ValueKind.BOUNDED_COLLECTION),
            form("ART_PATH", "controlPointCorners", ValueKind.BOUNDED_COLLECTION),
            form("ART_PATH", "translation", ValueKind.TEXT),
            object("ART_PATH", "name", ValueKind.TEXT),
            object("ART_PATH", "id", ValueKind.TEXT),
            object("ART_PATH", "visible", ValueKind.BOOLEAN),
            object("ART_PATH", "locked", ValueKind.BOOLEAN),
            object("ART_PATH", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("ART_PATH", "targetDeformer", ValueKind.TARGET_ID),
            object("ART_PATH", "labelColor", ValueKind.COLOR),
            object("ART_PATH", "divNum", ValueKind.INTEGER),
            object("ART_PATH", "lineAlgorithm", ValueKind.TEXT),
            object("ART_PATH", "lineAlignment", ValueKind.TEXT),
            object("ART_PATH", "brushGuid", ValueKind.TEXT),
            object("ART_PATH", "closed", ValueKind.BOOLEAN),
            object("ART_PATH", "colorComposition", ValueKind.TEXT),
            object("ART_PATH", "userData", ValueKind.TEXT),
            object("ART_PATH", "clippingMasks", ValueKind.TEXT),
            object("ART_PATH", "invertClippingMask", ValueKind.BOOLEAN),
            object("ART_PATH", "curveType", ValueKind.TEXT),
            object("ART_PATH", "keyforms", ValueKind.INTEGER),
            object("ART_PATH", "keyformBindings", ValueKind.INTEGER),
            object("ART_PATH_BRUSH", "id", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "name", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "drawingCurveType", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "widthCoefficient", ValueKind.NUMBER),
            object("ART_PATH_BRUSH", "textureUvData", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "fixWidthData", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "spriteData", ValueKind.TEXT),
            object("ART_PATH_BRUSH", "textureInput", ValueKind.TEXT),
            form("ALIAS", "drawOrder", ValueKind.INTEGER),
            form("ALIAS", "opacity", ValueKind.NUMBER),
            form("ALIAS", "multiplyColor", ValueKind.COLOR),
            form("ALIAS", "screenColor", ValueKind.COLOR),
            object("ALIAS", "id", ValueKind.TEXT),
            object("ALIAS", "name", ValueKind.TEXT),
            object("ALIAS", "visible", ValueKind.BOOLEAN),
            object("ALIAS", "locked", ValueKind.BOOLEAN),
            object("ALIAS", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("ALIAS", "targetDeformer", ValueKind.TARGET_ID),
            object("ALIAS", "labelColor", ValueKind.COLOR),
            object("ALIAS", "clippingMasks", ValueKind.TEXT),
            object("ALIAS", "referenceObjectGuid", ValueKind.TARGET_ID),
            object("ALIAS", "useOffscreen", ValueKind.BOOLEAN),
            object("ALIAS", "invertClippingMask", ValueKind.BOOLEAN),
            object("ALIAS", "colorComposition", ValueKind.TEXT),
            object("ALIAS", "alphaComposition", ValueKind.TEXT),
            object("SCENE", "name", ValueKind.TEXT),
            object("SCENE", "tag", ValueKind.TEXT),
            object("SCENE", "lockMarker", ValueKind.BOOLEAN),
            object("SCENE", "lockOnionSkinMarker", ValueKind.BOOLEAN),
            object("SCENE", "defaultParameterCurveType", ValueKind.TEXT),
            object("SCENE", "defaultPartCurveType", ValueKind.TEXT),
            object("SCENE", "fixAspect", ValueKind.BOOLEAN),
            object("SCENE", "targetVersion", ValueKind.TEXT),
            object("SCENE", "exportMotionFile", ValueKind.BOOLEAN),
            object("SCENE", "canvas", ValueKind.TEXT),
            object("SCENE", "marker", ValueKind.TEXT),
            object("SCENE", "onionSkinMarker", ValueKind.TEXT),
            object("SCENE", "movieInfo", ValueKind.TEXT),
            object("SCENE", "loopMotionEditAssist", ValueKind.BOOLEAN),
            object("SCENE", "selectStartFrame", ValueKind.INTEGER),
            object("SCENE", "selectEndFrame", ValueKind.INTEGER),
            object("SCENE", "selectStartRow", ValueKind.INTEGER),
            object("SCENE", "selectEndRow", ValueKind.INTEGER),
            object("SCENE", "absoluteRangeStart", ValueKind.INTEGER),
            object("SCENE", "absoluteRangeEnd", ValueKind.INTEGER),
            object("SCENE", "selectedTrack", ValueKind.TARGET_ID),
            object("SCENE", "dragOn", ValueKind.BOOLEAN),
            object("SCENE", "currentFramePos", ValueKind.INTEGER),
            object("SCENE", "previousFramePos", ValueKind.INTEGER),
            object("TRACK", "name", ValueKind.TEXT),
            object("TRACK", "start", ValueKind.INTEGER),
            object("TRACK", "internalOffset", ValueKind.INTEGER),
            object("TRACK", "duration", ValueKind.INTEGER),
            object("TRACK", "editable", ValueKind.BOOLEAN),
            object("TRACK", "visible", ValueKind.BOOLEAN),
            object("TRACK", "mute", ValueKind.BOOLEAN),
            object("TRACK", "guide", ValueKind.BOOLEAN),
            object("TRACK", "userData", ValueKind.TEXT),
            object("TRACK", "startFrame", ValueKind.INTEGER),
            object("TRACK", "formAnimation", ValueKind.BOUNDED_COLLECTION),
            object("TRACK", "formEditEffect", ValueKind.TEXT),
            object("PARAMETER", "value", ValueKind.NUMBER),
            object("PARAMETER", "id", ValueKind.TEXT),
            object("PARAMETER", "name", ValueKind.TEXT),
            object("PARAMETER", "description", ValueKind.TEXT),
            object("PARAMETER", "defaultValue", ValueKind.NUMBER),
            object("PARAMETER", "minValue", ValueKind.NUMBER),
            object("PARAMETER", "maxValue", ValueKind.NUMBER),
            object("PARAMETER", "repeat", ValueKind.BOOLEAN),
            object("PARAMETER", "combined", ValueKind.BOOLEAN),
            object("PARAMETER", "parentGroupGuid", ValueKind.TARGET_ID),
            object("PARAMETER", "decimalPlaces", ValueKind.INTEGER),
            object("PARAMETER", "snapEpsilon", ValueKind.NUMBER),
            object("PARAMETER", "paramType", ValueKind.TEXT),
            object("PARAMETER_GROUP", "id", ValueKind.TEXT),
            object("PARAMETER_GROUP", "name", ValueKind.TEXT),
            object("PARAMETER_GROUP", "description", ValueKind.TEXT),
            object("PARAMETER_GROUP", "parentGroupGuid", ValueKind.TARGET_ID),
            object("PARAMETER_GROUP", "childGuids", ValueKind.TEXT),
            object("PARAMETER_GROUP", "folderIsOpened", ValueKind.BOOLEAN),
            object("PARAMETER_GROUP", "labelColor", ValueKind.COLOR),
            form("PART", "drawOrder", ValueKind.INTEGER),
            form("PART", "opacity", ValueKind.NUMBER),
            form("PART", "multiplyColor", ValueKind.COLOR),
            form("PART", "screenColor", ValueKind.COLOR),
            object("PART", "id", ValueKind.TEXT),
            object("PART", "name", ValueKind.TEXT),
            object("PART", "visible", ValueKind.BOOLEAN),
            object("PART", "locked", ValueKind.BOOLEAN),
            object("PART", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("PART", "targetDeformer", ValueKind.TARGET_ID),
            object("PART", "labelColor", ValueKind.COLOR),
            object("PART", "enableDrawOrderGroup", ValueKind.BOOLEAN),
            object("PART", "defaultOrder", ValueKind.INTEGER),
            object("PART", "sketch", ValueKind.BOOLEAN),
            object("PART", "partsEditColor", ValueKind.COLOR),
            object("PART", "useOffscreen", ValueKind.BOOLEAN),
            object("PART", "clippingMasks", ValueKind.TEXT),
            object("PART", "invertClippingMask", ValueKind.BOOLEAN),
            object("PART", "colorComposition", ValueKind.TEXT),
            object("PART", "alphaComposition", ValueKind.TEXT),
            object("PART", "keyforms", ValueKind.INTEGER),
            object("PART", "keyformBindings", ValueKind.INTEGER),
            object("GLUE", "name", ValueKind.TEXT),
            object("GLUE", "id", ValueKind.TEXT),
            object("GLUE", "visible", ValueKind.BOOLEAN),
            object("GLUE", "locked", ValueKind.BOOLEAN),
            object("GLUE", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("GLUE", "targetDeformer", ValueKind.TARGET_ID),
            object("GLUE", "labelColor", ValueKind.COLOR),
            object("GLUE", "bindVertexUids", ValueKind.TEXT),
            object("GLUE", "weights", ValueKind.TEXT),
            object("GLUE", "editing", ValueKind.BOOLEAN),
            object("GLUE", "tabPosOnCanvas", ValueKind.TEXT),
            object("GLUE", "keyforms", ValueKind.INTEGER),
            object("GLUE", "keyformBindings", ValueKind.INTEGER),
            Map.entry(
                    new Key("GLUE", "intensity"),
                    new Descriptor(
                            "GLUE",
                            "intensity",
                            Set.of(
                                    HistoryEditContext.Kind.OBJECT,
                                    HistoryEditContext.Kind.DEFAULT_FORM,
                                    HistoryEditContext.Kind.KEYFORM,
                                    HistoryEditContext.Kind.MORPH_KEYFORM),
                            ValueKind.NUMBER)),
            object("GLUE", "drawableA", ValueKind.TARGET_ID),
            object("GLUE", "drawableB", ValueKind.TARGET_ID),
            form("WARP_DEFORMER", "opacity", ValueKind.NUMBER),
            form("WARP_DEFORMER", "multiplyColor", ValueKind.COLOR),
            form("WARP_DEFORMER", "screenColor", ValueKind.COLOR),
            form("WARP_DEFORMER", "controlPointPositions", ValueKind.BOUNDED_COLLECTION),
            form("WARP_DEFORMER", "translation", ValueKind.TEXT),
            object("WARP_DEFORMER", "id", ValueKind.TEXT),
            object("WARP_DEFORMER", "name", ValueKind.TEXT),
            object("WARP_DEFORMER", "visible", ValueKind.BOOLEAN),
            object("WARP_DEFORMER", "locked", ValueKind.BOOLEAN),
            object("WARP_DEFORMER", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("WARP_DEFORMER", "targetDeformer", ValueKind.TARGET_ID),
            object("WARP_DEFORMER", "labelColor", ValueKind.COLOR),
            object("WARP_DEFORMER", "col", ValueKind.INTEGER),
            object("WARP_DEFORMER", "row", ValueKind.INTEGER),
            object("WARP_DEFORMER", "quadTransform", ValueKind.BOOLEAN),
            object("WARP_DEFORMER", "keyforms", ValueKind.INTEGER),
            object("WARP_DEFORMER", "keyformBindings", ValueKind.INTEGER),
            object("WARP_DEFORMER", "autoYureConfig", ValueKind.TEXT),
            object("WARP_DEFORMER", "originalShape", ValueKind.TEXT),
            form("ROTATION_DEFORMER", "opacity", ValueKind.NUMBER),
            form("ROTATION_DEFORMER", "multiplyColor", ValueKind.COLOR),
            form("ROTATION_DEFORMER", "screenColor", ValueKind.COLOR),
            form("ROTATION_DEFORMER", "angle", ValueKind.NUMBER),
            form("ROTATION_DEFORMER", "origin", ValueKind.TEXT),
            form("ROTATION_DEFORMER", "scale", ValueKind.NUMBER),
            form("ROTATION_DEFORMER", "reflectX", ValueKind.BOOLEAN),
            form("ROTATION_DEFORMER", "reflectY", ValueKind.BOOLEAN),
            form("ROTATION_DEFORMER", "translation", ValueKind.TEXT),
            object("ROTATION_DEFORMER", "id", ValueKind.TEXT),
            object("ROTATION_DEFORMER", "name", ValueKind.TEXT),
            object("ROTATION_DEFORMER", "visible", ValueKind.BOOLEAN),
            object("ROTATION_DEFORMER", "locked", ValueKind.BOOLEAN),
            object("ROTATION_DEFORMER", "lockedInHierarchy", ValueKind.BOOLEAN),
            object("ROTATION_DEFORMER", "targetDeformer", ValueKind.TARGET_ID),
            object("ROTATION_DEFORMER", "labelColor", ValueKind.COLOR),
            object("ROTATION_DEFORMER", "baseAngle", ValueKind.NUMBER),
            object("ROTATION_DEFORMER", "useBoneUi", ValueKind.BOOLEAN),
            object("ROTATION_DEFORMER", "handleLengthOnCanvas", ValueKind.NUMBER),
            object("ROTATION_DEFORMER", "circleRadiusOnCanvas", ValueKind.NUMBER),
            object("ROTATION_DEFORMER", "keyforms", ValueKind.INTEGER),
            object("ROTATION_DEFORMER", "keyformBindings", ValueKind.INTEGER),
            object("ROTATION_DEFORMER", "originalShape", ValueKind.TEXT),
            object("DEFORMER", "originalShape", ValueKind.TEXT),
            object("MORPH_TARGET", "parameterGuid", ValueKind.TARGET_ID),
            object("MORPH_TARGET", "keyValue", ValueKind.NUMBER),
            object("MORPH_TARGET", "baseParameterMap", ValueKind.INTEGER),
            object("FORM_ANIMATION", "frame", ValueKind.TEXT),
            object("FORM_ANIMATION", "frames", ValueKind.TEXT),
            object("TEXTURE_ATLAS", "atlasLayout", ValueKind.INTEGER),
            object("AUTO_FACE_DEFORMER", "sliderValue", ValueKind.INTEGER),
            object("AUTO_YURE", "config", ValueKind.TEXT),
            document("DOCUMENT", "selection", ValueKind.INTEGER),
            document("DOCUMENT", "genericUndo", ValueKind.TEXT));

    private static final Map<Key, Descriptor> ALL_DESCRIPTORS = buildAllDescriptors();

    private SemanticHistoryOperationCatalog() {}

    private static Map<Key, Descriptor> buildAllDescriptors() {
        final java.util.LinkedHashMap<Key, Descriptor> combined = new java.util.LinkedHashMap<>(DESCRIPTORS);
        for (final NativeHistoryDomainCatalog.PropertyRule rule :
                NativeHistoryDomainCatalog.instance().properties()) {
            combined.putIfAbsent(
                    new Key(rule.targetType(), rule.property()),
                    new Descriptor(rule.targetType(), rule.property(), OBJECT_SCOPE, rule.valueKind()));
        }
        return Collections.unmodifiableMap(combined);
    }

    /**
     * Looks up the admitted descriptor for a projected target and property.
     *
     * @param targetType the projected target type
     * @param property   the projected property name
     * @return the descriptor, or empty when the pair is not admitted
     */
    public static Optional<Descriptor> descriptor(final String targetType, final String property) {
        return Optional.ofNullable(ALL_DESCRIPTORS.get(new Key(targetType, property)));
    }

    /**
     * Returns an unmodifiable view of the core scalar and form descriptors owned directly by
     * {@link PropertyUndoDecoder} and the core model decoders.
     *
     * @return all core admitted descriptors
     */
    public static Collection<Descriptor> coreDescriptors() {
        return Collections.unmodifiableCollection(DESCRIPTORS.values());
    }

    /**
     * Returns an unmodifiable view of every admitted descriptor in the catalog, aggregating core
     * descriptors with {@link NativeHistoryDomainCatalog}.
     *
     * @return all admitted descriptors
     */
    public static Collection<Descriptor> descriptors() {
        return Collections.unmodifiableCollection(ALL_DESCRIPTORS.values());
    }

    /**
     * Returns an unmodifiable set of every admitted target type in the catalog, aggregating core
     * descriptors with {@link NativeHistoryDomainCatalog}.
     *
     * @return all admitted target types
     */
    public static Set<String> targetTypes() {
        final LinkedHashSet<String> types = new LinkedHashSet<>();
        for (final Descriptor descriptor : ALL_DESCRIPTORS.values()) {
            types.add(descriptor.targetType());
        }
        for (final NativeHistoryDomainCatalog.TargetRule rule :
                NativeHistoryDomainCatalog.instance().targets()) {
            types.add(rule.targetType());
        }
        for (final NativeHistoryDomainCatalog.ListTargetRule rule :
                NativeHistoryDomainCatalog.instance().listTargets()) {
            types.add(rule.targetType());
        }
        return Collections.unmodifiableSet(types);
    }

    /**
     * Returns an unmodifiable set of every admitted property name in the catalog, aggregating core
     * descriptors with {@link NativeHistoryDomainCatalog}.
     *
     * @return all admitted property names
     */
    public static Set<String> properties() {
        final LinkedHashSet<String> props = new LinkedHashSet<>();
        for (final Descriptor descriptor : ALL_DESCRIPTORS.values()) {
            props.add(descriptor.property());
        }
        return Collections.unmodifiableSet(props);
    }

    /**
     * Calculates whether the pair is an admitted form-scoped colour channel ({@code multiplyColor}
     * or {@code screenColor}).
     *
     * @param targetType the projected target type
     * @param property   the projected property name
     * @return whether this channel carries a form-scoped colour change
     */
    public static boolean isColorChannel(final String targetType, final String property) {
        return descriptor(targetType, property)
                .filter(Descriptor::formScoped)
                .filter(descriptor -> descriptor.valueKind() == ValueKind.COLOR)
                .isPresent();
    }

    /**
     * Calculates whether the pair is an admitted form-scoped opacity channel.
     *
     * @param targetType the projected target type
     * @param property   the projected property name
     * @return whether this channel carries an opacity change
     */
    public static boolean isOpacityChannel(final String targetType, final String property) {
        return "opacity".equals(property)
                && descriptor(targetType, property)
                        .filter(Descriptor::formScoped)
                        .filter(descriptor -> descriptor.valueKind() == ValueKind.NUMBER)
                        .isPresent();
    }

    /**
     * Calculates whether the pair is an admitted form-scoped draw-order channel.
     *
     * @param targetType the projected target type
     * @param property   the projected property name
     * @return whether this channel carries a draw-order change
     */
    public static boolean isDrawOrderChannel(final String targetType, final String property) {
        return "drawOrder".equals(property)
                && descriptor(targetType, property)
                        .filter(Descriptor::formScoped)
                        .filter(descriptor -> descriptor.valueKind() == ValueKind.INTEGER)
                        .isPresent();
    }

    /**
     * Calculates whether the pair is an admitted appearance colour channel.
     *
     * <p>Opacity and draw order are classified separately via {@link #isOpacityChannel} and
     * {@link #isDrawOrderChannel} so they are never misclassified as colour changes.</p>
     *
     * @param targetType the projected target type
     * @param property   the projected property name
     * @return whether this channel carries a form-scoped colour change
     */
    public static boolean isAppearanceChannel(final String targetType, final String property) {
        return isColorChannel(targetType, property);
    }

    private static Map.Entry<Key, Descriptor> form(
            final String targetType, final String property, final ValueKind valueKind) {
        return Map.entry(new Key(targetType, property), new Descriptor(targetType, property, FORM_SCOPES, valueKind));
    }

    private static Map.Entry<Key, Descriptor> object(
            final String targetType, final String property, final ValueKind valueKind) {
        return Map.entry(new Key(targetType, property), new Descriptor(targetType, property, OBJECT_SCOPE, valueKind));
    }

    private static Map.Entry<Key, Descriptor> document(
            final String targetType, final String property, final ValueKind valueKind) {
        return Map.entry(
                new Key(targetType, property), new Descriptor(targetType, property, DOCUMENT_SCOPE, valueKind));
    }

    /**
     * One admitted target/property fact, with the scopes it is trusted in and its value kind.
     *
     * @param targetType      the projected target type
     * @param property        the projected property name
     * @param supportedScopes the edit-context scopes this fact may appear in
     * @param valueKind       the kind of value the channel carries
     */
    public record Descriptor(
            String targetType, String property, Set<HistoryEditContext.Kind> supportedScopes, ValueKind valueKind) {
        /**
         * Reads whether this fact is trusted in one edit context.
         *
         * @param scope the edit-context kind to test
         * @return whether this fact is admitted in that scope
         */
        public boolean supports(final HistoryEditContext.Kind scope) {
            return supportedScopes.contains(scope);
        }

        /** {@return whether this fact is admitted at form scope rather than object scope} */
        public boolean formScoped() {
            return !Collections.disjoint(supportedScopes, FORM_SCOPES);
        }
    }

    /** The kind of value an admitted channel carries. */
    public enum ValueKind {
        /** Text. */
        TEXT,
        /** Number. */
        NUMBER,
        /** Integer. */
        INTEGER,
        /** Boolean. */
        BOOLEAN,
        /** Color. */
        COLOR,
        /** Target id. */
        TARGET_ID,
        /** Bounded collection. */
        BOUNDED_COLLECTION
    }

    private record Key(String targetType, String property) {}
}
