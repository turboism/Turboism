package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Version-pinned Cubism internal names for temporary deform handler hooks and rendering.
 *
 * <p>The {@code temporary-deform} target-class table owns every obfuscated owner and member name,
 * so a newly reviewed generation changes data only. The table also declares the two classes the
 * transformer may rewrite, and the profile refuses a table whose scoping disagrees with the names
 * it resolves.</p>
 *
 * @param editorVersion the editor version
 * @param managerInternalName the manager internal name
 * @param handlerInterfaceInternalName the handler interface internal name
 * @param snapshotInternalName the snapshot internal name
 * @param enumInternalName the enum internal name
 * @param toolDetailInternalName the tool detail internal name
 * @param lockMethodName the lock method name
 * @param unlockMethodName the unlock method name
 * @param pointShaderClassName the point shader class name
 * @param pointShaderMethodName the point shader method name
 * @param cursorClassName the cursor class name
 * @param hoverCursorMethodName the hover cursor method name
 * @param defaultCursorMethodName the default cursor method name
 * @param shiftMethodName the shift method name
 * @param ctrlMethodName the ctrl method name
 * @param hitRadiusMethodName the hit radius method name
 * @param hasHandlerTypeMethod whether has handler type method
 * @param bezierCacheKeyClassName the bezier cache key class name
 * @param comboBoxInternalName the combo box internal name
 * @param comboBoxOnSelectedField the combo box on selected field
 * @param comboBoxSetOnSelectedMethod the combo box set on selected method
 * @param comboBoxSetOnSelectedDescriptor the combo box set on selected descriptor
 */
public record TemporaryDeformHostProfile(
        String editorVersion,
        String managerInternalName,
        String handlerInterfaceInternalName,
        String snapshotInternalName,
        String enumInternalName,
        String toolDetailInternalName,
        String lockMethodName,
        String unlockMethodName,
        String pointShaderClassName,
        String pointShaderMethodName,
        String cursorClassName,
        String hoverCursorMethodName,
        String defaultCursorMethodName,
        String shiftMethodName,
        String ctrlMethodName,
        String hitRadiusMethodName,
        boolean hasHandlerTypeMethod,
        String bezierCacheKeyClassName,
        String comboBoxInternalName,
        String comboBoxOnSelectedField,
        String comboBoxSetOnSelectedMethod,
        String comboBoxSetOnSelectedDescriptor) {

    private static final String TABLE = "temporary-deform";

    // ---- Table value ids; the reviewed obfuscated names live in the table, not here ----
    private static final String MANAGER = "managerInternalName";
    private static final String HANDLER_INTERFACE = "handlerInterfaceInternalName";
    private static final String SNAPSHOT = "snapshotInternalName";
    private static final String ENUM = "enumInternalName";
    private static final String TOOL_DETAIL = "toolDetailInternalName";
    private static final String LOCK = "lockMethodName";
    private static final String UNLOCK = "unlockMethodName";
    private static final String POINT_SHADER_CLASS = "pointShaderClassName";
    private static final String POINT_SHADER_METHOD = "pointShaderMethodName";
    private static final String CURSOR_CLASS = "cursorClassName";
    private static final String SHIFT = "shiftMethodName";
    private static final String CTRL = "ctrlMethodName";
    private static final String HIT_RADIUS = "hitRadiusMethodName";
    private static final String HAS_HANDLER_TYPE = "hasHandlerTypeMethod";
    private static final String BEZIER_CACHE_KEY_INTERNAL_NAME = "bezierCacheKeyInternalName";
    private static final String COMBO_BOX_INTERNAL_NAME = "comboBoxInternalName";
    private static final String COMBO_BOX_ON_SELECTED_FIELD = "comboBoxOnSelectedField";
    private static final String COMBO_BOX_SET_ON_SELECTED_METHOD = "comboBoxSetOnSelectedMethod";
    private static final String COMBO_BOX_SET_ON_SELECTED_DESCRIPTOR = "comboBoxSetOnSelectedDescriptor";

    /** Hover-cursor accessor every reviewed generation declares under this name. */
    private static final String HOVER_CURSOR_METHOD = hostSymbol("hoverCursorMethod");

    /** Default-cursor accessor every reviewed generation declares under this name. */
    private static final String DEFAULT_CURSOR_METHOD = hostSymbol("defaultCursorMethod");

    /**
     * Creates a new {@code TemporaryDeformHostProfile} instance.
     *
     * @param editorVersion the editor version
     * @param managerInternalName the manager internal name
     * @param handlerInterfaceInternalName the handler interface internal name
     * @param snapshotInternalName the snapshot internal name
     * @param enumInternalName the enum internal name
     * @param toolDetailInternalName the tool detail internal name
     * @param lockMethodName the lock method name
     * @param unlockMethodName the unlock method name
     * @param pointShaderClassName the point shader class name
     * @param pointShaderMethodName the point shader method name
     * @param cursorClassName the cursor class name
     * @param hoverCursorMethodName the hover cursor method name
     * @param defaultCursorMethodName the default cursor method name
     * @param shiftMethodName the shift method name
     * @param ctrlMethodName the ctrl method name
     * @param hitRadiusMethodName the hit radius method name
     * @param hasHandlerTypeMethod whether has handler type method
     * @param bezierCacheKeyClassName the bezier cache key class name
     * @param comboBoxInternalName the combo box internal name
     * @param comboBoxOnSelectedField the combo box on selected field
     * @param comboBoxSetOnSelectedMethod the combo box set on selected method
     * @param comboBoxSetOnSelectedDescriptor the combo box set on selected descriptor
     */
    public TemporaryDeformHostProfile {
        Objects.requireNonNull(editorVersion, "editorVersion");
        Objects.requireNonNull(managerInternalName, "managerInternalName");
        Objects.requireNonNull(handlerInterfaceInternalName, "handlerInterfaceInternalName");
        Objects.requireNonNull(snapshotInternalName, "snapshotInternalName");
        Objects.requireNonNull(enumInternalName, "enumInternalName");
        Objects.requireNonNull(toolDetailInternalName, "toolDetailInternalName");
        Objects.requireNonNull(lockMethodName, "lockMethodName");
        Objects.requireNonNull(unlockMethodName, "unlockMethodName");
        Objects.requireNonNull(pointShaderClassName, "pointShaderClassName");
        Objects.requireNonNull(pointShaderMethodName, "pointShaderMethodName");
        Objects.requireNonNull(cursorClassName, "cursorClassName");
        Objects.requireNonNull(hoverCursorMethodName, "hoverCursorMethodName");
        Objects.requireNonNull(defaultCursorMethodName, "defaultCursorMethodName");
        Objects.requireNonNull(shiftMethodName, "shiftMethodName");
        Objects.requireNonNull(ctrlMethodName, "ctrlMethodName");
        Objects.requireNonNull(hitRadiusMethodName, "hitRadiusMethodName");
        Objects.requireNonNull(bezierCacheKeyClassName, "bezierCacheKeyClassName");
        Objects.requireNonNull(comboBoxInternalName, "comboBoxInternalName");
        Objects.requireNonNull(comboBoxOnSelectedField, "comboBoxOnSelectedField");
        Objects.requireNonNull(comboBoxSetOnSelectedMethod, "comboBoxSetOnSelectedMethod");
        Objects.requireNonNull(comboBoxSetOnSelectedDescriptor, "comboBoxSetOnSelectedDescriptor");
    }

    /**
     * Returns the verified host profile for an exact Cubism Editor version, if supported.
     *
     * @param version the version
     * @return the for version
     */
    public static Optional<TemporaryDeformHostProfile> forVersion(final String version) {
        if (version == null || !ReviewedHostArtifacts.reviewedCubismVersions().contains(version)) {
            return Optional.empty();
        }
        return Optional.of(profileFor(version));
    }

    /**
     * Resolves the verified host profile from an admitted Editor-model resolver.
     *
     * @param resolver the resolver
     * @return the resulting temporary deform host profile
     */
    public static TemporaryDeformHostProfile from(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final String version = resolver.admittedCubismVersion();
        return forVersion(version)
                .orElseThrow(() ->
                        new IllegalStateException("temporary deform tools do not support Cubism version " + version));
    }

    /**
     * Returns the host classes the reviewed table admits for rewriting.
     *
     * @return the target class names
     */
    public Set<String> targetClassNames() {
        return Set.copyOf(TargetClassTable.classes(TABLE, editorVersion));
    }

    private static TemporaryDeformHostProfile profileFor(final String version) {
        final TemporaryDeformHostProfile profile = new TemporaryDeformHostProfile(
                version,
                TargetClassTable.value(TABLE, version, MANAGER),
                TargetClassTable.value(TABLE, version, HANDLER_INTERFACE),
                TargetClassTable.value(TABLE, version, SNAPSHOT),
                TargetClassTable.value(TABLE, version, ENUM),
                TargetClassTable.value(TABLE, version, TOOL_DETAIL),
                TargetClassTable.value(TABLE, version, LOCK),
                TargetClassTable.value(TABLE, version, UNLOCK),
                TargetClassTable.value(TABLE, version, POINT_SHADER_CLASS),
                TargetClassTable.value(TABLE, version, POINT_SHADER_METHOD),
                TargetClassTable.value(TABLE, version, CURSOR_CLASS),
                HOVER_CURSOR_METHOD,
                DEFAULT_CURSOR_METHOD,
                TargetClassTable.value(TABLE, version, SHIFT),
                TargetClassTable.value(TABLE, version, CTRL),
                TargetClassTable.value(TABLE, version, HIT_RADIUS),
                TargetClassTable.flag(TABLE, version, HAS_HANDLER_TYPE),
                TargetClassTable.value(TABLE, version, BEZIER_CACHE_KEY_INTERNAL_NAME)
                        .replace('/', '.'),
                TargetClassTable.value(TABLE, version, COMBO_BOX_INTERNAL_NAME),
                TargetClassTable.value(TABLE, version, COMBO_BOX_ON_SELECTED_FIELD),
                TargetClassTable.value(TABLE, version, COMBO_BOX_SET_ON_SELECTED_METHOD),
                TargetClassTable.value(TABLE, version, COMBO_BOX_SET_ON_SELECTED_DESCRIPTOR));
        final Set<String> declared = profile.targetClassNames();
        final Set<String> named =
                Set.of(profile.managerInternalName(), profile.toolDetailInternalName(), profile.comboBoxInternalName());
        if (!declared.equals(named)) {
            throw new IllegalStateException("temporary-deform table scopes " + declared + " for version " + version
                    + " but the reviewed names are " + named);
        }
        return profile;
    }
}
