package dev.turboism.sdk.ui.deformertree;

/**
 * Destination parent target requested when reparenting a custom object in the Deformer tree.
 *
 * <p>A custom object in the Deformer tab can be placed at the top-level root, nested under a
 * native Cubism deformer/object (identified by its GUID), or nested under another synthetic
 * custom object (identified by its {@code objectId}).</p>
 */
public sealed interface DeformerTreeParentTarget
        permits DeformerTreeParentTarget.Root,
                DeformerTreeParentTarget.NativeObject,
                DeformerTreeParentTarget.CustomObject {

    /** Top-level Deformer tree root placement (no parent deformer). */
    record Root() implements DeformerTreeParentTarget {

        /** Shared singleton instance representing top-level root placement. */
        public static final Root INSTANCE = new Root();
    }

    /**
     * Placement as a child of a native Cubism Deformer tree node.
     *
     * @param guid native Cubism object GUID string
     */
    record NativeObject(String guid) implements DeformerTreeParentTarget {

        /**
         * Validates that {@code guid} is non-blank.
         *
         * @param guid native object GUID string
         */
        public NativeObject {
            guid = DeformerTreeContracts.requireText(guid, "guid");
        }
    }

    /**
     * Placement as a child of another synthetic custom object in the Deformer tree.
     *
     * @param objectId parent custom object identifier
     */
    record CustomObject(String objectId) implements DeformerTreeParentTarget {

        /**
         * Validates that {@code objectId} is non-blank.
         *
         * @param objectId parent custom object identifier
         */
        public CustomObject {
            objectId = DeformerTreeContracts.requireText(objectId, "objectId");
        }
    }

    /**
     * Returns the shared top-level root target.
     *
     * @return root placement target
     */
    static Root root() {
        return Root.INSTANCE;
    }

    /**
     * Creates a native object parent target.
     *
     * @param guid native Cubism object GUID string
     * @return native parent target
     */
    static NativeObject nativeObject(final String guid) {
        return new NativeObject(guid);
    }

    /**
     * Creates a custom object parent target.
     *
     * @param objectId parent custom object identifier
     * @return custom object parent target
     */
    static CustomObject customObject(final String objectId) {
        return new CustomObject(objectId);
    }
}
